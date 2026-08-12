package com.smartpatch.panel.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
@RequiredArgsConstructor
@Slf4j
public class PortOverviewRealtimeService {

    private final JdbcTemplate jdbcTemplate;
    private final PortOverviewEventBroadcaster broadcaster;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onChanged(PortOverviewChanged event) {
        Set<Long> deviceIds = new LinkedHashSet<>();
        if (event.deviceId() != null) {
            deviceIds.add(event.deviceId());
        }
        try {
            if (event.dtuId() != null && event.panelId() != null) {
                deviceIds.addAll(jdbcTemplate.queryForList(
                    "select device_id from dtu_panels where dtu_id = ? and panel_id = ? and active = true and device_id is not null",
                    Long.class,
                    event.dtuId(),
                    event.panelId()
                ));
            } else if (event.dtuId() != null) {
                deviceIds.addAll(jdbcTemplate.queryForList(
                    "select distinct device_id from dtu_panels where dtu_id = ? and active = true and device_id is not null order by device_id",
                    Long.class,
                    event.dtuId()
                ));
            }
            if (event.plannedLinkId() != null) {
                deviceIds.addAll(jdbcTemplate.queryForList(
                    """
                    select distinct port.device_id
                    from planned_port_links link
                    join ports port on port.id = link.port_a_id or port.id = link.port_b_id
                    where link.id = ?
                    order by port.device_id
                    """,
                    Long.class,
                    event.plannedLinkId()
                ));
            }
        } catch (RuntimeException error) {
            log.error("Failed to resolve port overview realtime event identities: type={}", event.type(), error);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", event.type());
        payload.put("deviceIds", new ArrayList<>(deviceIds));
        payload.put("portIds", event.portIds());
        payload.put("plannedLinkId", event.plannedLinkId());
        payload.put("sourceTimestamp", event.sourceTimestamp());
        payload.put("occurredAt", Instant.now().toString());
        broadcaster.broadcast(payload);
    }
}
