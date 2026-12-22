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
    private final com.smartpatch.panel.rack.RackEventPublisher rackEvents;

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
            if ("DTU_STATUS".equals(event.type()) && event.dtuId() != null) {
                jdbcTemplate.queryForList("""
                    select distinct scope.rack_id, c.id as "dtuId", c.code, c.online_status as "onlineStatus",
                           c.heartbeat_time as "heartbeatTime"
                    from dtu_controllers c join dtu_rack_scope scope on scope.dtu_id=c.id where c.id=?
                    """, event.dtuId()).forEach(row -> rackEvents.publish(((Number)row.remove("rack_id")).longValue(),
                        "DTU_HEARTBEAT", row));
            } else if (event.dtuId() != null && !deviceIds.isEmpty()) {
                jdbcTemplate.queryForList("""
                    with affected as (select id,rack_id from devices where id = any(?))
                    select rack_id from affected where rack_id is not null
                    union
                    select link.rack_id from affected a join ports p on p.device_id=a.id
                    join planned_port_links link on link.port_b_id=p.id and link.status='ACTIVE'
                    """, Long.class, (Object) deviceIds.toArray(Long[]::new))
                    .forEach(id -> rackEvents.publish(id, "RFID_STATUS_CHANGED", Map.of(
                        "source", event.type(), "deviceIds", deviceIds, "portIds", event.portIds())));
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
