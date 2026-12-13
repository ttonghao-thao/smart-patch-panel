package com.smartpatch.panel.service;

import com.smartpatch.panel.nms.NmsAlertLifecycleService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MonitorAlerts {
    private final JdbcTemplate jdbc;
    private final NmsAlertLifecycleService lifecycle;

    @org.springframework.beans.factory.annotation.Value("${app.nms.rules.repeat-seconds:300}")
    private int repeatSeconds = 300;

    @Transactional
    public void observe(String key, String type, boolean critical, String source, long id,
                        String title, String content, Map<String,?> evidence) {
        title = title.substring(0,Math.min(240,title.length()));
        content = content.substring(0,Math.min(990,content.length()));
        jdbc.queryForList("select pg_advisory_xact_lock(hashtext(?))",key);
        var active = jdbc.queryForList("select id,alert_type,title,content from alerts where merge_key=? and "
            + NmsAlertLifecycleService.ACTIVE_ALERT_FILTER + " for update",key);
        if (!active.isEmpty()) {
            var row = active.get(0);
            long alert = ((Number) row.get("id")).longValue();
            if (type == null) {
                if ("PLANNED_LINK".equals(source)) lifecycle.recoverObservedLink(alert,content);
                else lifecycle.transition(alert,"recover","system",content);
                return;
            }
            if (type.equals(row.get("alert_type")) && content.equals(row.get("content")) && title.equals(row.get("title"))) return;
            jdbc.update("update alerts set alert_type=? where id=?", type,alert);
        }
        if (type==null) return;
        boolean publish=critical || repeatSeconds<=0 || !Boolean.TRUE.equals(jdbc.queryForObject("""
            select exists(select 1 from alerts where merge_key=? and alert_type=?
                and first_seen_at>now()-?*interval '1 second')
            """,Boolean.class,key,type,repeatSeconds));
        lifecycle.raise(type,critical ? "critical" : "warning",source,id,title,content,key,evidence,publish);
    }
}
