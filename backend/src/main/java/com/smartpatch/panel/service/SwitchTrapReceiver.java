package com.smartpatch.panel.service;

import com.smartpatch.panel.common.FailureDetails;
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
    private volatile Map<String, Object> lastRejection = Map.of();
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
            log.error("Trap listener failed address={} udpPort={} check=private-address/UDP-bind exception={}",
                FailureDetails.field("container".equals(bind) ? hostIp : bind), port, FailureDetails.describe(e));
        }
    }

    public Map<String,Object> status() {
        return Map.of("state", state, "port", port, "address", "container".equals(bind) ? hostIp : bind,
            "rejected", rejected.sum(), "lastRejection", lastRejection, "dropped", dropped.sum(),
            "failed", failed.sum(), "queued", worker.getQueue().size());
    }

    synchronized boolean allow(long second) {
        if (window!=second) { window=second; received=0; }
        return ++received<=rate;
    }

    @Override public <A extends Address> void processPdu(CommandResponderEvent<A> event) {
        if (!(event.getPeerAddress() instanceof UdpAddress peer)) return;
        String ip = peer.getInetAddress().getHostAddress();
        int model = event.getMessageProcessingModel();
        if (!allow(System.nanoTime() / 1000000000L)) {
            drop(ip, String.valueOf(model), "rate-limit");
            return;
        }
        if (model != SnmpConstants.version1 && model != SnmpConstants.version2c) {
            reject(ip, String.valueOf(model), "unsupported-version", null);
            return;
        }
        String version = model == SnmpConstants.version1 ? "v1" : "v2c";
        var pdu = event.getPDU();
        if (pdu == null || pdu.getType() != (model == SnmpConstants.version1 ? PDU.V1TRAP : PDU.TRAP)) {
            reject(ip, version, "unexpected-pdu", null);
            return;
        }
        TrapDecoder.Notice notice;
        try {
            notice = TrapDecoder.parse(pdu, mappings);
        } catch (RuntimeException error) {
            failed.increment();
            log.error("Trap decode failed source={} version={} exception={}", ip, version, FailureDetails.describe(error));
            return;
        }
        if (notice == null || event.getSecurityName() == null) {
            reject(ip, version, notice == null ? "invalid-genericTrap-or-snmpTrapOID" : "missing-community", notice);
            return;
        }
        var secret = event.getSecurityName().clone();
        try {
            worker.execute(() -> {
                try {
                    transaction.executeWithoutResult(tx -> record(ip, version, secret, notice));
                } catch (Exception error) {
                    failed.increment();
                    log.error("Trap transaction failed source={} version={} oid={} event={} ifIndex={} exception={}",
                        ip, version, FailureDetails.field(notice.oid()), notice.type(), notice.index(), FailureDetails.describe(error));
                } finally {
                    Arrays.fill(secret, (byte) 0);
                }
            });
        } catch (RejectedExecutionException full) {
            Arrays.fill(secret, (byte) 0);
            drop(ip, version, worker.isShutdown() ? "shutdown" : "queue-full");
        }
    }

    private long lastDropSecond = -1;

    private synchronized void drop(String ip, String version, String reason) {
        dropped.increment();
        long second = System.nanoTime() / 1000000000L;
        if (second == lastDropSecond) return;
        lastDropSecond = second;
        log.warn("Trap dropped source={} version={} reason={} rate={} queued={} droppedTotal={}",
            ip, version, reason, rate, worker.getQueue().size(), dropped.sum());
    }

    private void reject(String ip, String version, String reason, TrapDecoder.Notice notice) {
        lastRejection = Map.of("source", ip, "version", version, "reason", reason, "time", java.time.Instant.now().toString());
        rejected.increment();
        log.warn("Trap rejected source={} version={} reason={} oid={}", ip, version, reason,
            notice == null ? "-" : FailureDetails.field(notice.oid()));
    }

    void record(String ip, String version, byte[] secret, TrapDecoder.Notice n) {
        // Keep the original eligibility predicate, including SQL NULL semantics.
        // A stale row must neither authorize a packet nor hide a unique eligible target.
        var candidates = jdbc.queryForList("""
            select sw.id, sw.snmp_community, lower(sw.snmp_version) as version,
              case
                when d.id is null then 'missing-asset'
                when d.status is distinct from 'ACTIVE' then 'inactive-asset'
                when upper(d.device_type) is distinct from 'SWITCH' then 'not-switch'
                when sw.polling_enabled is not true then 'polling-disabled'
                when d.ip_address is distinct from sw.mgmt_ip then 'asset-ip-mismatch'
                when (lower(d.snmp_version) = lower(sw.snmp_version)) is not true then 'asset-version-mismatch'
                when (d.snmp_community = sw.snmp_community) is not true then 'asset-community-mismatch'
              end as rejection
            from nms_switches sw left join devices d on d.id=sw.device_id
            where sw.mgmt_ip=?
            """, ip);
        var rows = candidates.stream().filter(row -> row.get("rejection") == null).toList();
        if (rows.isEmpty()) {
            String reason = candidates.isEmpty() ? "unmatched-management-ip"
                : candidates.size() == 1 ? (String) candidates.get(0).get("rejection") : "multiple-ineligible-targets";
            reject(ip, version, reason, n);
            return;
        }
        if (rows.size()!=1 || !version.equals(rows.get(0).get("version")) ||
            !(rows.get(0).get("snmp_community") instanceof String key) ||
            key.isBlank() || !MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8),secret)) {
            String reason = rows.size() > 1 ? "ambiguous-switch"
                : !version.equals(rows.get(0).get("version")) ? "version-mismatch" : "community-mismatch";
            reject(ip, version, reason, n);
            return;
        }
        long id = ((Number)rows.get(0).get("id")).longValue();
        logNotification(id, ip, version, n);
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

    private void logNotification(long id, String ip, String version, TrapDecoder.Notice n) {
        var header = n.header();
        int status = (int) header.getOrDefault("errorStatus", 0);
        int index = (int) header.getOrDefault("errorIndex", 0);
        String errorOid = index > 0 && index <= n.bindings().size()
            ? FailureDetails.field(n.bindings().get(index - 1).oid()) : "-";
        boolean warning = status != 0 || index != 0
            || Set.of("AUTHENTICATION_FAILURE", "LINK_DOWN", "EGP_NEIGHBOR_LOSS", "SECURITY", "MAC_FLAP").contains(n.type());
        var states = n.bindings().stream()
            .filter(b -> ("ifAdminStatus".equals(b.name()) || "ifOperStatus".equals(b.name())) && b.meaning() != null)
            .limit(8).map(b -> b.name() + "=" + b.meaning()).toList();
        log.atLevel(warning ? org.slf4j.event.Level.WARN : org.slf4j.event.Level.INFO)
            .log("Trap received switchId={} source={} version={} oid={} event={} ifIndex={} states={} bindings={} "
                + "requestId={} errorStatus={} errorIndex={} errorText={} errorOid={} genericTrap={} specificTrap={}",
                id, ip, version, FailureDetails.field(n.oid()), n.type(), n.index(), states, n.bindings().size(),
                header.get("requestId"), header.get("errorStatus"), header.get("errorIndex"),
                status > 0 && status <= PDU.inconsistentName ? PDU.toErrorStatusText(status) : "-", errorOid,
                header.get("genericTrap"), header.get("specificTrap"));
    }

    @PreDestroy void close() throws IOException {
        if (receiver!=null) receiver.close();
        worker.shutdownNow();
    }
}
