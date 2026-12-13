package com.smartpatch.panel.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.snmp4j.*;
import org.snmp4j.mp.SnmpConstants;
import org.snmp4j.smi.*;
import org.snmp4j.transport.DefaultUdpTransportMapping;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
@Slf4j
public class SwitchTrapReceiver implements CommandResponder {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final ObjectMapper mapper;
    @Value("${app.nms.trap.bind:}") String bind;
    @Value("${app.nms.trap.port:1162}") int port;
    @Value("${app.nms.trap.rate:100}") int rate;
    @Value("${app.nms.trap.dedup:10}") int dedup;
    @Value("${app.nms.trap.delay:10}") int delay;
    @Value("${app.nms.trap.private-oids:}") String privateOids;
    private final Map<String,String> mappings = new HashMap<>();
    private final LongAdder dropped = new LongAdder();
    private final LongAdder failed = new LongAdder();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(512),r -> new Thread(r,"snmp-traps"));
    private volatile String state = "DISABLED";
    private Snmp receiver;
    private long window;
    private int received;

    @PostConstruct void start() {
        if (bind.isBlank()) return;
        try {
            for (String entry : privateOids.split(",")) {
                var parts=entry.trim().split("=");
                if (parts.length==2 && parts[0].startsWith("1.3.6.1.4.1.") &&
                    parts[1].matches("MAC_(ADD|DELETE|MOVE|FLAP)|SECURITY|STP|HEALTH|REPORT"))
                    mappings.put(parts[0],parts[1]);
            }
            var address=InetAddress.getByName(bind);
            if (!address.isSiteLocalAddress() && !address.isLoopbackAddress()) throw new IOException();
            receiver=new Snmp(new DefaultUdpTransportMapping(new UdpAddress(address,port)));
            receiver.addCommandResponder(this);
            receiver.listen();
            state="LISTENING";
        } catch (Exception e) {
            state="ERROR";
            log.warn("Trap 未启动，请检查管理地址和 UDP 端口");
        }
    }

    public Map<String,Object> status() {
        return Map.of("state",state,"dropped",dropped.sum(),"failed",failed.sum(),"queued",worker.getQueue().size());
    }

    synchronized boolean allow(long second) {
        if (window!=second) { window=second; received=0; }
        return ++received<=rate;
    }

    record Notice(String oid,String type,Integer index,Map<String,String> bindings) {}
    static Notice parse(PDU pdu, Map<String,String> vendor) {
        if (pdu==null || pdu.size()>64) return null;
        String oid;
        if (pdu instanceof PDUv1 v1 && pdu.getType()==PDU.V1TRAP) {
            int generic=v1.getGenericTrap();
            oid=generic==6 ? v1.getEnterprise().toDottedString()+".0."+v1.getSpecificTrap()
                : "1.3.6.1.6.3.1.1.5."+(generic+1);
        } else if (pdu.getType()==PDU.TRAP && pdu.getVariable(SnmpConstants.snmpTrapOID) instanceof OID trap) {
            oid=trap.toDottedString();
        } else return null;
        String type=switch(oid) {
            case "1.3.6.1.6.3.1.1.5.1" -> "COLD_START";
            case "1.3.6.1.6.3.1.1.5.2" -> "WARM_START";
            case "1.3.6.1.6.3.1.1.5.3" -> "LINK_DOWN";
            case "1.3.6.1.6.3.1.1.5.4" -> "LINK_UP";
            case "1.3.6.1.2.1.17.0.1","1.3.6.1.2.1.17.0.2" -> "STP";
            default -> vendor.getOrDefault(oid,"UNKNOWN");
        };
        Integer index=null;
        var bindings=new LinkedHashMap<String,String>();
        for (var b : pdu.getVariableBindings()) {
            var key=b.getOid().toDottedString();
            var v=b.getVariable();
            if (key.startsWith("1.3.6.1.2.1.2.2.1.1.") && v instanceof Integer32 n && n.getValue()>0) index=n.getValue();
            bindings.put(key,v instanceof Integer32 || v instanceof UnsignedInteger32 || v instanceof Counter64
                || v instanceof OID ? v.toString() : "[redacted]");
        }
        return new Notice(oid,type,index,bindings);
    }

    @Override public <A extends Address> void processPdu(CommandResponderEvent<A> event) {
        int version=event.getMessageProcessingModel();
        if (!(event.getPeerAddress() instanceof UdpAddress peer) ||
            version!=SnmpConstants.version1 && version!=SnmpConstants.version2c) return;
        if (!allow(System.nanoTime()/1000000000L)) { dropped.increment(); return; }
        var notice=parse(event.getPDU(),mappings);
        if (notice==null || event.getSecurityName()==null) return;
        var secret=event.getSecurityName().clone();
        try {
            worker.execute(() -> {
                try {
                    var json=mapper.writeValueAsString(notice.bindings());
                    transaction.executeWithoutResult(tx -> record(peer.getInetAddress().getHostAddress(),
                        version==SnmpConstants.version1 ? "v1":"v2c",secret,notice,json));
                } catch (Exception e) { failed.increment(); }
                finally { Arrays.fill(secret,(byte)0); }
            });
        } catch (RejectedExecutionException full) { Arrays.fill(secret,(byte)0); dropped.increment(); }
    }

    private void record(String ip,String version,byte[] secret,Notice n,String json) {
        var rows=jdbc.queryForList("""
            select sw.id,sw.snmp_community from nms_switches sw left join devices d on d.id=sw.device_id
            where sw.mgmt_ip=? and lower(sw.snmp_version)=? and sw.polling_enabled and (d.id is null or d.status='ACTIVE')
            """,ip,version);
        Long id=null;
        if (rows.size()==1 && rows.get(0).get("snmp_community") instanceof String key &&
            !key.isBlank() && MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8),secret))
            id=((Number)rows.get(0).get("id")).longValue();
        String result=id==null?"UNVERIFIED":"UNKNOWN".equals(n.type())?"UNKNOWN":"PENDING";
        int changed=jdbc.update("""
            update switch_traps set last_seen_at=now(),repeats=repeats+1 where id=(
                select id from switch_traps where source_ip=? and oid=? and switch_id is not distinct from ?::bigint
                and version=? and if_index is not distinct from ?::integer and received_at>now()-?*interval '1 second'
                and bindings-'1.3.6.1.2.1.1.3.0' = ?::jsonb-'1.3.6.1.2.1.1.3.0'
                order by received_at desc limit 1)
            """,ip,n.oid(),id,version,n.index(),dedup,json);
        if (changed>0) return;
        jdbc.update("""
            insert into switch_traps(switch_id,source_ip,version,oid,event_type,if_index,state,bindings)
            values(?,?,?,?,?,?,?,?::jsonb)
            """,id,ip,version,n.oid(),n.type(),n.index(),result,json);
        if ("PENDING".equals(result)) jdbc.update("""
            update nms_switches set recheck_at=least(recheck_at,now()+?*interval '1 second') where id=?
            """,Math.max(1,delay),id);
    }

    @PreDestroy void close() throws IOException {
        if (receiver!=null) receiver.close();
        worker.shutdownNow();
    }
}
