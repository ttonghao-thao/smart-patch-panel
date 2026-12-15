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
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.context.ApplicationEventPublisher events;

    record Received(long switchId) {}
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final ObjectMapper mapper;
    @Value("${app.nms.trap.bind:}") String bind;
    @Value("${APP_NMS_TRAP_HOST_IP:}") String hostIp = "";
    @Value("${app.nms.trap.port:1162}") int port;
    @Value("${app.nms.trap.rate:100}") int rate;
    @Value("${app.nms.trap.dedup:10}") int dedup;
    @Value("${app.nms.trap.delay:10}") int delay;
    @Value("${app.nms.trap.private-oids:}") String privateOids;
    private final Map<String,String> mappings = new HashMap<>();
    private final LongAdder dropped = new LongAdder();
    private final LongAdder rejected = new LongAdder();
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
            boolean container = "container".equals(bind);
            var address = InetAddress.getByName(container ? hostIp : bind);
            if (container) {
                if (!address.isSiteLocalAddress() || !address.getHostAddress().equals(hostIp)) throw new IOException();
                address = InetAddress.getByName("0.0.0.0");
            } else if (!address.isSiteLocalAddress() && !address.isLoopbackAddress()) throw new IOException();
            var transport = new DefaultUdpTransportMapping(new UdpAddress(address,port));
            transport.setMaxInboundMessageSize(65535);
            receiver = new Snmp(transport);
            receiver.addCommandResponder(this);
            receiver.listen();
            state="LISTENING";
        } catch (Exception e) {
            state="ERROR";
            log.warn("Trap 未启动，请检查管理地址和 UDP 端口");
        }
    }

    public Map<String,Object> status() {
        return Map.of("state",state,"port",port,"address","container".equals(bind) ? hostIp : bind,"rejected",rejected.sum(),"dropped",dropped.sum(),"failed",failed.sum(),"queued",worker.getQueue().size());
    }

    synchronized boolean allow(long second) {
        if (window!=second) { window=second; received=0; }
        return ++received<=rate;
    }

    @Override public <A extends Address> void processPdu(CommandResponderEvent<A> event) {
        int version=event.getMessageProcessingModel();
        if (!(event.getPeerAddress() instanceof UdpAddress peer) ||
            version!=SnmpConstants.version1 && version!=SnmpConstants.version2c) return;
        if (!allow(System.nanoTime()/1000000000L)) { dropped.increment(); return; }
        var pdu = event.getPDU();
        if (pdu == null || pdu.getType() != (version == SnmpConstants.version1 ? PDU.V1TRAP : PDU.TRAP)) return;
        var notice=TrapDecoder.parse(pdu,mappings);
        if (notice==null || event.getSecurityName()==null) return;
        var secret=event.getSecurityName().clone();
        try {
            worker.execute(() -> {
                try {
                    transaction.executeWithoutResult(tx -> record(peer.getInetAddress().getHostAddress(),
                        version==SnmpConstants.version1 ? "v1":"v2c",secret,notice));
                } catch (Exception e) { failed.increment(); }
                finally { Arrays.fill(secret,(byte)0); }
            });
        } catch (RejectedExecutionException full) { Arrays.fill(secret,(byte)0); dropped.increment(); }
    }

    void record(String ip, String version, byte[] secret, TrapDecoder.Notice n) {
        var rows = jdbc.queryForList("""
            select sw.id,sw.snmp_community,lower(sw.snmp_version) as version from nms_switches sw join devices d on d.id=sw.device_id
            where sw.mgmt_ip=? and sw.polling_enabled and d.status='ACTIVE' and upper(d.device_type)='SWITCH'
              and d.ip_address=sw.mgmt_ip and lower(d.snmp_version)=lower(sw.snmp_version)
              and d.snmp_community=sw.snmp_community
            """, ip);
        if (rows.size()!=1 || !version.equals(rows.get(0).get("version")) ||
            !(rows.get(0).get("snmp_community") instanceof String key) ||
            key.isBlank() || !MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8),secret)) {
            rejected.increment();
            return;
        }
        long id = ((Number)rows.get(0).get("id")).longValue();
        String json, detail;
        byte[] hash;
        try {
            json = mapper.writeValueAsString(n.summary());
            detail = mapper.writeValueAsString(Map.of("header",n.header(),"bindings",n.bindings()));
            var values = n.bindings().stream().filter(b -> !"sysUpTime".equals(b.name())).toList();
            hash = MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(values));
        } catch (IOException | java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException("Trap encoding failed", error);
        }
        var existing = jdbc.queryForList("""
            update switch_traps set last_seen_at=now(),repeats=repeats+1 where id=(
                select id from switch_traps where source_ip=? and oid=? and switch_id=? and version=?
                and event_type=? and binding_hash=? and received_at>now()-?*interval '1 second'
                and state in ('PENDING','UNKNOWN') order by received_at desc limit 1)
            returning id
            """, Long.class, ip, n.oid(), id, version, n.type(), hash, dedup);
        Long trap = existing.isEmpty() ? jdbc.queryForObject("""
            insert into switch_traps(switch_id,source_ip,version,oid,event_type,if_index,state,bindings,binding_hash)
            values(?,?,?,?,?,?,?,?::jsonb,?) returning id
            """, Long.class, id, ip, version, n.oid(), n.type(), n.index(), n.known() ? "PENDING" : "UNKNOWN", json, hash)
            : existing.get(0);
        jdbc.update("insert into switch_trap_packets(trap_id,detail) values(?,?::jsonb)",trap,detail);
        if (existing.isEmpty() && n.known()) jdbc.update("""
            update nms_switches set recheck_at=least(recheck_at,now()+?*interval '1 second') where id=?
            """,Math.max(1,delay),id);
        if (events != null && n.known()) events.publishEvent(new Received(id));
    }

    @PreDestroy void close() throws IOException {
        if (receiver!=null) receiver.close();
        worker.shutdownNow();
    }
}
