package com.smartpatch.panel.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DtuPresenceService {

    private final JdbcTemplate jdbcTemplate;

    @Scheduled(fixedDelayString = "${app.mqtt.heartbeat-check-ms:30000}")
    @Transactional
    public int markHeartbeatTimeouts() {
        return jdbcTemplate.update(
            """
            update dtu_controllers
            set online_status = 'OFFLINE',
                mqtt_connected = false,
                panel_online = 0,
                panel_offline = coalesce(panel_count, (select count(*) from dtu_panels p where p.dtu_id = dtu_controllers.id and p.active)),
                offline_at = now(),
                offline_reason = 'HEARTBEAT_TIMEOUT',
                updated_at = now()
            where archived = false
              and online_status = 'ONLINE'
              and coalesce(last_presence_at, heartbeat_time, last_register_at) < now() - interval '180 seconds'
            """
        );
    }
}
