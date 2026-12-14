package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.SwitchTrapReceiver;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/nms/observations")
@PreAuthorize("isAuthenticated()")
public class SwitchObservationController {
    private final JdbcTemplate jdbc;
    private final SwitchTrapReceiver receiver;
    @Value("${app.nms.trap.window:300}") int window;
    @Value("${app.nms.snmp.fixed-delay-ms:300000}") long period;

    @PutMapping("/{id}/interval")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    public void interval(@PathVariable long id,@RequestParam int seconds) {
        if (seconds!=0 && (seconds<30 || seconds>86400))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                "采集间隔需在 30 至 86400 秒之间，0 表示继承全局设置");
        if (jdbc.update("update nms_switches set poll_seconds=nullif(?,0) where id=?",seconds,id)==0)
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "交换机不存在，无法更新采集周期");
    }

    @GetMapping("/traps")
    public Map<String,Object> traps() {
        return Map.of("receiver",receiver.status(),"window",window,"rows",jdbc.queryForList("""
            select sw.switch_name,t.switch_id,t.source_ip,t.version,t.event_type,t.if_index,t.state,t.oid,
                (array_agg(t.id order by t.last_seen_at desc,t.id desc))[1] as trap_id,
                (array_agg(t.port_check order by t.last_seen_at desc,t.id desc))[1] as port_check,
                (array_agg(t.port_check_diagnostic order by t.last_seen_at desc,t.id desc))[1] as port_check_diagnostic,
                max(t.last_seen_at) as last_seen_at,sum(t.repeats) as total,count(*) as events,
                string_agg(t.id::text,',' order by t.last_seen_at desc,t.id desc) filter(where t.binding_hash is not null) as packet_groups,
                (array_agg(t.bindings::text order by t.last_seen_at desc))[1] as bindings
            from (select * from switch_traps order by last_seen_at desc,id desc limit 2000) t
            left join nms_switches sw on sw.id=t.switch_id
            group by sw.switch_name,t.switch_id,t.source_ip,t.version,t.event_type,t.if_index,t.state,t.oid,
                floor(extract(epoch from t.received_at)/?)
            order by last_seen_at desc limit 100
            """,Math.max(window,1)));
    }

    @GetMapping("/traps/{id}/packets")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    public PacketPage packets(@PathVariable long id, @RequestParam(required=false) Long before) {
        var rows = jdbc.queryForList("""
            select id::text as packet_id,received_at,detail::text as detail
            from switch_trap_packets where trap_id=? and id<?
            order by id desc limit 6
            """,id,before == null ? Long.MAX_VALUE : before);
        boolean more = rows.size() > 5;
        if (more) rows.remove(5);
        return new PacketPage(rows, more ? rows.get(4).get("packet_id").toString() : null);
    }

    public record PacketPage(List<Map<String,Object>> rows, String nextBefore) {}

    @GetMapping
    public Map<String,Object> summary(@RequestParam(required=false) Long switchId) {
        var result=jdbc.queryForMap("""
            with monitored as (
              select *,last_poll_time<now()-2*coalesce(poll_seconds*1000,?)*interval '1 millisecond' as stale
              from nms_switches where polling_enabled
            ), incidents as (
              select * from alerts where source_type in ('SWITCH','SWITCH_PORT','MAC_EVENT')
                and lifecycle_status in ('ACTIVE','ACKED','PROCESSING')
            )
            select count(*) filter(where online_status='ONLINE' and not stale) as online,
               count(*) filter(where online_status='OFFLINE' and not stale) as offline,
               count(*) filter(where stale or last_poll_time is null or online_status='UNKNOWN') as unknown,
               max(last_successful_poll_at) as latest,
               (select count(*) from nms_switch_ports p join monitored m on p.switch_id=m.id
                where p.status<>'STALE' and p.device_port_id is not null) as ports,
               (select count(distinct source_id) from incidents where source_type='SWITCH_PORT') as abnormal,
               (select count(distinct e.device_port_id) from incidents a join nms_mac_events e on a.source_id=e.id
                  where a.source_type='MAC_EVENT' and a.alert_type='MAC_OVER_LIMIT') as suspect,
               (select count(*) from incidents) as alerts from monitored
            """,period);
        result.put("receiver",receiver.status());
        result.put("health",jdbc.queryForList("""
            select s.id,s.switch_name,s.poll_seconds,s.last_poll_time,s.online_status,s.reach_failures,s.last_poll_diagnostic,
             case when last_poll_time<now()-2*coalesce(poll_seconds*1000,?)*interval '1 millisecond' then 'STALE'
                else collection_status end as collection_status,
             m.metrics->>'ticks' as ticks,m.metrics->>'cpu' as cpu,m.metrics->>'memory' as memory,m.metrics->>'temperature' as temperature
            from nms_switches s left join switch_metrics m on m.switch_id=s.id and m.sampled_at=s.last_successful_poll_at
            where s.polling_enabled and (?::bigint is null or s.id=?) order by s.id limit 100
            """,period,switchId,switchId));
        return result;
    }

    @GetMapping("/trend")
    public List<Map<String,Object>> trend(@RequestParam long devicePortId) {
        return jdbc.queryForList("""
            select sampled_at,oper_status,speed_mbps,round(utilization::numeric,2) as utilization,
                round(errors_per_sec::numeric,3) as errors_per_sec from switch_port_samples
            where device_port_id=? order by sampled_at desc limit 24
            """,devicePortId);
    }
}
