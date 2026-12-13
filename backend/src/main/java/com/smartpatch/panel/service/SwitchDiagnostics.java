package com.smartpatch.panel.service;

import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class SwitchDiagnostics {
    private final JdbcTemplate jdbc;
    private final MonitorAlerts alerts;
    @Value("${app.nms.snmp.fixed-delay-ms:300000}") long period;
    @Value("${app.nms.rules.down-seconds:30}") int down;
    @Value("${app.nms.rules.changes:6}") int changes;
    @Value("${app.nms.rules.errors-per-sec:1}") double errors;
    @Value("${app.nms.rules.utilization:85}") double utilization;
    @Value("${app.nms.rules.busy-seconds:900}") int busy;

    @Scheduled(scheduler="switchScheduler",fixedDelayString="${app.nms.rules.delay-ms:30000}")
    public void analyze() {
        var active=new HashSet<>(jdbc.queryForList("""
            select merge_key from alerts where source_type in ('SWITCH','MAC_EVENT','SWITCH_PORT')
              and lifecycle_status in ('ACTIVE','ACKED','PROCESSING')
            """,String.class));
        for (var s:jdbc.queryForList("""
            select sw.id,sw.switch_name,sw.online_status,sw.collection_status,sw.last_poll_time,
              sw.last_successful_poll_at,sw.reach_failures,
              sw.last_poll_time<now()-2*coalesce(sw.poll_seconds*1000,?)*interval '1 millisecond' as stale,
              (m.metrics->>'ticks')::bigint as ticks, previous.ticks as previous_ticks,
              exists (select 1 from switch_traps t where t.switch_id=sw.id and t.state='REVIEWED'
                and t.event_type in ('COLD_START','WARM_START')
                and t.received_at between previous.sampled_at and m.sampled_at) as startup_event
            from nms_switches sw left join switch_metrics m on m.switch_id=sw.id and m.sampled_at=sw.last_successful_poll_at
            left join lateral (select sampled_at,(metrics->>'ticks')::bigint as ticks from switch_metrics
                where switch_id=sw.id and sampled_at<m.sampled_at order by sampled_at desc limit 1) previous on true
            where sw.polling_enabled and sw.last_poll_time is not null
            """,period)) {
            long id=number(s,"id");
            boolean stale=yes(s,"stale");
            boolean offline=!stale && "OFFLINE".equals(s.get("online_status"));
            String key="SWITCH:"+id;
            // sysUpTime can wrap or reset on agent restart. Require matching authenticated startup evidence.
            if (!stale && !offline && "COMPLETE".equals(s.get("collection_status"))
                && s.get("ticks")!=null && s.get("previous_ticks")!=null) {
                boolean reset=number(s,"ticks")<number(s,"previous_ticks");
                String rebootKey="SWITCH_RESTART:"+id;
                if (reset && yes(s,"startup_event"))
                    alerts.observe(rebootKey,"SWITCH_RESTART",false,"SWITCH",id,s.get("switch_name")+" · 疑似重启",
                        "运行时间回退且收到已复查的启动事件，核验设备和 SNMP 代理日志",s);
                else if (!reset && active.contains(rebootKey) && number(s,"ticks")>number(s,"previous_ticks"))
                    alerts.observe(rebootKey,null,false,"SWITCH",id,"","后续采集确认运行时间递增",s);
            }
            if (stale && active.contains(key)) continue;
            String type=offline?"SWITCH_OFFLINE":stale || !"COMPLETE".equals(s.get("collection_status"))?"SNMP_COLLECTION":null;
            if (type!=null || active.contains(key)) alerts.observe(key,type,offline,"SWITCH",id,
                s.get("switch_name")+(offline?" · 交换机离线":" · SNMP 采集异常"),
                offline?"连续可达性检查失败，核对管理网络及设备供电":type==null?"采集恢复":"数据过期或不完整，核对采集配置与设备能力",s);
        }
        for (var e:jdbc.queryForList("""
            select e.id,e.status,e.event_type,e.message,e.mac_address,e.event_time,e.detail_json::text as details,l.*
            from nms_mac_events e join switch_port_location l on l.switch_port_id=e.switch_port_id and l.device_port_id=e.device_port_id
            join nms_switches sw on sw.id=e.switch_id
            left join alerts a on a.merge_key='MAC_EVENT:'||e.id
            where (e.status in ('RECOVERED','CLOSED') and a.lifecycle_status in ('ACTIVE','ACKED','PROCESSING'))
                or (e.status='OPEN' and e.event_type<>'MAC_LOST' and a.id is null and sw.online_status='ONLINE'
                    and sw.collection_status='COMPLETE' and sw.last_successful_poll_at>now()-interval '30 minutes'
                    and e.event_time>now()-interval '30 minutes')
            """)) {
            long id=number(e,"id");
            if ("OPEN".equals(e.get("status"))) correlate(e,"event_time");
            alerts.observe("MAC_EVENT:"+id,"OPEN".equals(e.get("status"))?(String)e.get("event_type"):null,
                false,"MAC_EVENT",id,e.get("switch_name")+" · "+e.get("if_name")+" · "+e.get("event_type"),
                e.get("message")+" · "+e.get("location"),e);
        }
        for (var p:jdbc.queryForList("""
            select l.*,sp.mac_count,sp.admin_status,sp.oper_status,policy.port_role,policy.baseline_mbps,policy.important,
              latest.speed_mbps,latest.errors_per_sec,latest.utilization,latest.sampled_at,
              prior.speed_mbps as last_speed,prior.errors_per_sec as last_errors,prior.oper_status as last_oper,
              prior.sampled_at<=latest.sampled_at-?*interval '1 second' as confirmed,
              m.metrics->'bridges'->>sp.if_index::text as neighbor,
              not exists(select 1 from nms_switches registered
                where lower(registered.sys_name)=lower(m.metrics->'bridges'->>sp.if_index::text)
                   or lower(registered.switch_name)=lower(m.metrics->'bridges'->>sp.if_index::text)) as unregistered,
              h.low,h.covered,h.n,h.measured,h.flaps
            from switch_port_location l join nms_switch_ports sp on sp.id=l.switch_port_id
            join nms_switches sw on sw.id=l.switch_id
            join switch_metrics m on m.switch_id=sw.id and m.sampled_at=sw.last_successful_poll_at
            join nms_mac_policies policy on policy.device_port_id=l.device_port_id and policy.status='ACTIVE'
            join switch_port_samples latest on latest.switch_port_id=sp.id and latest.sampled_at=sw.last_successful_poll_at
              and latest.device_port_id=l.device_port_id
            left join lateral (
                select * from switch_port_samples where switch_port_id=sp.id and device_port_id=l.device_port_id
                    and sampled_at<latest.sampled_at and sampled_at>latest.sampled_at-interval '30 minutes'
                order by sampled_at desc limit 1
            ) prior on true
            left join lateral (
                select min(utilization) as low,extract(epoch from latest.sampled_at-min(sampled_at)) as covered,
                    count(*) as n,count(utilization) as measured,
                    count(*) filter(where oper_status<>previous and sampled_at>latest.sampled_at-interval '5 minutes') as flaps
                from (select *,lag(oper_status) over(order by sampled_at) as previous from switch_port_samples
                    where switch_port_id=sp.id and device_port_id=l.device_port_id and sampled_at>latest.sampled_at-
                    (?+coalesce(sw.poll_seconds,?))*interval '1 second') hist
            ) h on true
            where sw.online_status='ONLINE' and sw.collection_status='COMPLETE' and sp.status<>'STALE'
              and sw.last_successful_poll_at>now()-2*coalesce(sw.poll_seconds*1000,?)*interval '1 millisecond'
            """,down,Math.max(300,busy),period/1000,period)) {
            boolean up="UP".equals(p.get("oper_status"));
            boolean isDown="DOWN".equals(p.get("oper_status"));
            if (p.get("neighbor")!=null && Set.of("NORMAL_TERMINAL","CAMERA","PRINTER","ACCESS_CONTROL").contains(p.get("port_role")))
                rule(active,p,"LLDP_UNREGISTERED",yes(p,"unregistered"),"发现疑似未登记桥接邻居 "+p.get("neighbor"));
            if ("RESERVED".equals(p.get("port_role"))) {
                rule(active,p,"RESERVED_ACTIVE",number(p,"mac_count")>0,"预留端口出现终端");
            }
            if (!"UP".equals(p.get("admin_status")) || !(up||isDown)) continue;
            if (yes(p,"important") && (up || yes(p,"confirmed") && "DOWN".equals(p.get("last_oper"))))
                rule(active,p,"IMPORTANT_DOWN",isDown,"重要端口持续断开");
            if (number(p,"n")>=2) rule(active,p,"PORT_FLAPPING",number(p,"flaps")>=changes,"端口频繁变化");
            if (!up) continue;
            if (p.get("baseline_mbps")!=null && number(p,"last_speed")>0 && number(p,"speed_mbps")>0)
                rule(active,p,"PORT_SPEED",Math.max(number(p,"speed_mbps"),number(p,"last_speed"))<number(p,"baseline_mbps"),"协商速率持续低于基线");
            if (p.get("errors_per_sec")!=null && p.get("last_errors")!=null)
                rule(active,p,"PORT_QUALITY",Math.min(decimal(p,"errors_per_sec"),decimal(p,"last_errors"))>errors,"CRC 或收发错误持续增加");
            if (number(p,"covered")>=busy && number(p,"n")==number(p,"measured") && number(p,"n")>=3)
                rule(active,p,"PORT_BUSY",decimal(p,"low")>utilization,"带宽利用率持续过高");
        }
    }

    private void rule(Set<String> active,Map<String,Object> p,String type,boolean problem,String reason) {
        long id=number(p,"switch_port_id");
        String key=type+":"+id;
        if (!problem && !active.contains(key)) return;
        if (problem && !active.contains(key)) correlate(p,"sampled_at");
        alerts.observe(key,problem?type:null,false,"SWITCH_PORT",id,p.get("switch_name")+" · "+p.get("if_name")+" · "+reason,
            problem?p.get("location")+" · 核对端口策略、终端与物理跳线":"有效采集确认恢复",p);
    }
    private void correlate(Map<String,Object> evidence,String time) {
        if (evidence.get("link_id")==null) return;
        // Use the planned patch port and the actual RFID event clock. Never infer continuity from an empty event stream.
        var facts=jdbc.queryForList("""
            select v.panel_status,v.panel_observed_at,v.state as verification_state,
                   ev.event_type as jumper_event,to_timestamp(ev.payload_timestamp/1000.0) as jumper_event_at
            from planned_port_links link join ports patch on patch.id=link.port_b_id
            join panel_runtime panel on panel.device_id=patch.device_id and panel.active
            left join planned_link_verifications v on v.planned_link_id=link.id
            left join lateral (
                select f.event_type,f.payload_timestamp from nms_patch_panel_event_facts f
                where f.dtu_id=panel.dtu_id and f.panel_id=panel.panel_id and f.port_no=patch.port_id
                  and f.fact_type='EVENT' and f.event_type in ('CONNECT','DISCONNECT','MOVE')
                  and f.payload_timestamp between extract(epoch from ?::timestamp-interval '5 minutes')*1000
                    and extract(epoch from ?::timestamp+interval '30 seconds')*1000
                  and f.payload_timestamp>=extract(epoch from link.updated_at)*1000
                order by f.payload_timestamp desc limit 1
            ) ev on true
            where link.id=? and link.status='ACTIVE' and link.port_a_id=? and link.updated_at<=?::timestamp
            """,evidence.get(time),evidence.get(time),evidence.get("link_id"),evidence.get("device_port_id"),evidence.get(time));
        if (facts.size()==1) evidence.putAll(facts.get(0));
    }

    private boolean yes(Map<String,Object> row,String k) { return Boolean.TRUE.equals(row.get(k)); }
    private long number(Map<String,Object> row,String k) { return row.get(k) instanceof Number n?n.longValue():0; }
    private double decimal(Map<String,Object> row,String k) { return ((Number)row.get(k)).doubleValue(); }
}
