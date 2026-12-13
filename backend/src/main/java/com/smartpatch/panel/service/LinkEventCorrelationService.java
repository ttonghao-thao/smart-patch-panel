package com.smartpatch.panel.service;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class LinkEventCorrelationService {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final LinkHealthService health;
    private final LinkAlarmCorrelationService alarms;
    private final Set<Long> links = new HashSet<>();
    private final Set<Long> switches = new HashSet<>();
    private long nextSweep;
    private boolean pendingFacts;

    @Value("${app.nms.link-window-seconds:10}") int window = 10;

    @TransactionalEventListener
    public synchronized void changed(PortOverviewChanged event) {
        if (event.plannedLinkId()!=null) links.add(event.plannedLinkId());
        if ("PORT_EVENT".equals(event.type()) || "PORT_ALARM".equals(event.type())) {
            // Even an ignored/late event can complete a historical Trap.
            pendingFacts = true;
        }
    }

    @TransactionalEventListener
    public synchronized void trapped(SwitchTrapReceiver.Received event) { switches.add(event.switchId()); }

    @TransactionalEventListener
    public synchronized void sampled(SwitchPollScheduler.Sample event) { switches.add(event.id()); }

    @Scheduled(scheduler="switchScheduler",fixedDelay=2000)
    public void refresh() {
        boolean full = System.currentTimeMillis() >= nextSweep;
        Long[] plans;
        Long[] devices;
        synchronized (this) {
            if (!full && !pendingFacts && links.isEmpty() && switches.isEmpty()) return;
            plans = links.toArray(Long[]::new);
            devices = switches.toArray(Long[]::new);
            pendingFacts = false;
            links.clear();
            switches.clear();
        }
        transactions.executeWithoutResult(tx -> {
            if (!Boolean.TRUE.equals(jdbc.queryForObject(
                "select pg_try_advisory_xact_lock(hashtext('spp-link-health'))",Boolean.class))) return;
            correlate();
            health.compute(full,plans,devices);
            alarms.evaluate();
        });
        if (full) nextSweep = System.currentTimeMillis() + Duration.ofSeconds(30).toMillis();
    }

    // Replay recent arrivals, including older event clocks. A late fact updates the same Trap row.
    void correlate() {
        var since = jdbc.queryForObject("""
            select coalesce(max(computed_at)-interval '5 minutes',localtimestamp-interval '30 minutes')
            from link_health_states
            """,java.sql.Timestamp.class);
        // Keep standalone insertions and removals even when the switch sends no Trap.
        jdbc.update("""
            insert into link_event_correlations(planned_link_id,plan_version,location,switch_port_id,patch_port_id,
                event_key,observed_at,diagnosis,fact_id,uid)
            select l.planned_link_id,l.plan_version,l.location,l.switch_port_id,l.port_b_id,'F:'||f.id,
                to_timestamp(f.payload_timestamp/1000.0),coalesce(f.alarm_type,f.event_type,'RFID'),f.id,
                coalesce(f.actual_jumper_uid,f.previous_jumper_uid)
            from link_endpoints l join nms_patch_panel_event_facts f on f.dtu_id=l.dtu_id
                and f.panel_id=l.panel_id and f.port_no=l.panel_port and f.fact_type in ('EVENT','ALARM')
                and f.payload_timestamp between extract(epoch from l.plan_version::timestamptz)*1000
                    and extract(epoch from now())*1000
            where f.received_at>=?
            on conflict do nothing
            """,since);
        jdbc.update("""
            with affected as (
                select id from switch_traps where received_at>=? or checked_at>=?
                union
                select t.id from nms_patch_panel_event_facts f
                join link_endpoints l on l.dtu_id=f.dtu_id and l.panel_id=f.panel_id and l.panel_port=f.port_no
                join switch_traps t on t.switch_id=l.switch_id and t.if_index=l.if_index
                    and t.received_at between to_timestamp(f.payload_timestamp/1000.0)-?*interval '1 second'
                                         and to_timestamp(f.payload_timestamp/1000.0)+?*interval '1 second'
                where f.received_at>=? and f.fact_type in ('EVENT','ALARM')
            ), pairs as (
                select l.*,t.id as tid,t.received_at,t.event_type as trap_type,t.port_check,t.checked_at,
                    f.id as fid,f.event_type,f.actual_jumper_uid,f.previous_jumper_uid,f.expected_jumper_uid,f.alarm_type
                from link_endpoints l join switch_traps t on t.switch_id=l.switch_id and t.if_index=l.if_index
                    and t.received_at>=l.plan_version and t.event_type in ('LINK_UP','LINK_DOWN')
                left join lateral (
                    select * from nms_patch_panel_event_facts p where p.dtu_id=l.dtu_id and p.panel_id=l.panel_id
                      and p.port_no=l.panel_port and p.fact_type in ('EVENT','ALARM')
                      and p.payload_timestamp<=extract(epoch from now())*1000
                      and p.payload_timestamp>=extract(epoch from l.plan_version::timestamptz)*1000
                      and p.payload_timestamp between (extract(epoch from t.received_at::timestamptz)-?)*1000
                          and (extract(epoch from t.received_at::timestamptz)+?)*1000
                    order by abs(p.payload_timestamp-extract(epoch from t.received_at::timestamptz)*1000),p.id desc limit 1
                ) f on true
                where t.id in (select id from affected)
            )
            insert into link_event_correlations as old(planned_link_id,plan_version,location,switch_port_id,
                patch_port_id,event_key,observed_at,diagnosis,fact_id,trap_id,uid,port_check,checked_at)
            select planned_link_id,plan_version,location,switch_port_id,port_b_id,'T:'||tid,received_at,
                case when trap_type='LINK_UP' and (actual_jumper_uid<>expected_jumper_uid or alarm_type='ILLEGAL_CONNECT') then 'UID_MISMATCH_UP'
                     when trap_type='LINK_UP' and event_type in ('CONNECT','MOVE') then 'CONNECTED_UP'
                     when trap_type='LINK_DOWN' and (event_type='DISCONNECT' or alarm_type='ILLEGAL_DISCONNECT') then 'DISCONNECTED_DOWN'
                     else 'TRAP_ONLY' end,
                fid,tid,coalesce(actual_jumper_uid,previous_jumper_uid),port_check,checked_at from pairs
            on conflict(planned_link_id,plan_version,event_key) do update set
                fact_id=excluded.fact_id,uid=excluded.uid,diagnosis=excluded.diagnosis,
                port_check=excluded.port_check,checked_at=excluded.checked_at
            where (old.fact_id,old.checked_at) is distinct from (excluded.fact_id,excluded.checked_at)
              and (excluded.fact_id is not null or old.fact_id is null)
            """,since,since,Math.max(1,window),Math.max(1,window),since,Math.max(1,window),Math.max(1,window));
    }
}
