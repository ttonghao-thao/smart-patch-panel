package com.smartpatch.panel.topology;

import com.smartpatch.panel.service.snmp.NmsSnmpTarget;
import com.smartpatch.panel.service.snmp.NmsSnmpSwitchCollector;
import java.io.IOException;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class CapwapAssociationProvider implements WirelessAssociationProvider {
    private final NmsSnmpSwitchCollector collector;
    private final NmsSnmpTarget target;
    private volatile List<Association> current = List.of();
    private volatile String state;

    public CapwapAssociationProvider(NmsSnmpSwitchCollector collector,
            @Value("${APP_CAPWAP_HOST:}") String host, @Value("${APP_CAPWAP_COMMUNITY:}") String community) {
        this.collector = collector;
        target = new NmsSnmpTarget(null,host.trim(),"v2c",community);
        state = host.isBlank() ? "DISABLED" : community.isBlank() ? "INCOMPLETE" : "PENDING";
    }

    @Scheduled(scheduler="switchScheduler",fixedDelay=60000)
    public void poll() {
        if (target.host().isBlank() || target.community().isBlank()) return;
        try {
            var start = Instant.now();
            var grouped = new TreeMap<String,List<Station>>();
            collector.stationTable(target).forEach((station,ap) ->
                grouped.computeIfAbsent(ap,k -> new ArrayList<>()).add(new Station(station,null,null)));
            current = grouped.entrySet().stream().map(entry -> new Association(entry.getKey(),"AP · "+entry.getKey(),
                start,start.plusSeconds(120),List.copyOf(entry.getValue()))).toList();
            state = current.isEmpty() ? "NO_EVIDENCE" : "READY";
        } catch (IOException | RuntimeException failed) {
            current = List.of();
            state = "FAILED";
        }
    }

    public String status() {
        var snapshot = current;
        return !snapshot.isEmpty() && !snapshot.get(0).expiresAt().isAfter(Instant.now()) ? "STALE" : state;
    }

    public List<Association> snapshot() { return current; }
}
