package com.smartpatch.panel.service;

import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

@Service
@RequiredArgsConstructor
public class CascadeMonitor {
    private final PanelMonitoring monitoring;
    private final MonitorAlerts alerts;
    @org.springframework.beans.factory.annotation.Value("${app.monitor.flap-count:6}")
    private int flapCount = 6;
    private final JdbcTemplate jdbc;

    record Finding(String type, boolean critical, String reason) {}

    static Finding analyze(PanelMonitoring.Bus bus) {
        var rows = bus.panels();
        if (rows.isEmpty() || !"ONLINE".equals(bus.dtuStatus())) return null;
        if (bus.unknown()>0) return new Finding("MONITOR_STALE",false,"监控数据不足或已过期，暂不判断故障");
        if (bus.offline()==0) return null;
        if (bus.offline()==1) {
            for (var row : rows) {
                if (Boolean.TRUE.equals(row.get("runtime_missing"))) {
                    return new Finding("PANEL_OFFLINE",false,row.get("address")+"号配线架离线");
                }
            }
        }
        if (bus.port()!=null && bus.offline()==rows.size())
            return new Finding("DTU_PORT_OFFLINE",true,"配线架全部离线，疑似管理口或总线异常");
        if (bus.offline()==1) return new Finding("PANEL_OFFLINE",false,"疑似单配线架异常");
        for (int i=0; i<rows.size(); i++) {
            if (!Objects.equals(rows.get(i).get("address"),i+1))
                return new Finding("PANEL_MULTIPLE",false,"多设备通信异常，级联地址不连续");
        }
        int first = (int)bus.online();
        if (first>0 && rows.subList(first,rows.size()).stream().allMatch(r -> "OFFLINE".equals(r.get("communication"))))
            return new Finding("CASCADE_INTERRUPTED",true,"疑似级联通信中断，最后正常 " + rows.get(first-1).get("panel_id")
                + "，首个异常 " + rows.get(first).get("panel_id") + "，仅为疑似边界");
        return new Finding("PANEL_MULTIPLE",false,"多设备离线，检查总线通信质量");
    }

    @TransactionalEventListener(condition = "#root.args[0].type() == 'DTU_REGISTER' || "
        + "#root.args[0].type() == 'DTU_STATUS' || #root.args[0].type() == 'PANEL_STATUS'")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onObservation(PortOverviewChanged event) {
        long id = event.dtuId();
        if (!"DTU_REGISTER".equals(event.type()) && !Boolean.TRUE.equals(jdbc.queryForObject("""
            select exists(select 1 from dtu_controllers where id=? and panel_offline>0)
                or exists(select 1 from alerts where source_type='DTU' and source_id=?
                    and lifecycle_status in ('ACTIVE','ACKED','PROCESSING'))
            """,Boolean.class,id,id))) return;
        recheck(id,null);
    }

    public void afterPanelDeletion(long id) {
        recheck(id,"BUS:"+id+":1");
    }

    private void recheck(long id,String deletedBus) {
        var buses = monitoring.load(id);
        if (buses.isEmpty()) return;
        var active = new HashSet<>(jdbc.queryForList("""
            select merge_key from alerts where source_type='DTU' and source_id=?
              and lifecycle_status in ('ACTIVE','ACKED','PROCESSING')
            """,String.class,id));
        if (deletedBus!=null && active.contains(deletedBus) && buses.stream()
            .filter(b -> deletedBus.equals("BUS:"+id+":"+Objects.requireNonNullElse(b.port(),0)))
            .allMatch(b -> b.offline()==0 && b.unknown()==0)) {
            alerts.observe(deletedBus,null,false,"DTU",id,"","离线配线架已删除，该组无其他异常",Map.of());
            active.remove(deletedBus);
        }
        evaluate(id,buses,active);
    }

    private void evaluate(long id,List<PanelMonitoring.Bus> buses,Set<String> active) {
        var bus = buses.get(0);
        if ("OFFLINE".equals(bus.dtuStatus())) {
            alerts.observe("DTU:"+id,"DTU_OFFLINE",true,"DTU",id,bus.code()+" 离线",
                bus.location()+" · 上级通信不可达，请检查 DTU 供电、网络与 MQTT",Map.of("ports",buses));
            return;
        }
        if (!"ONLINE".equals(bus.dtuStatus())) return;
        if (active.contains("DTU:"+id)) alerts.observe("DTU:"+id,null,false,"DTU",id,"","DTU 已恢复有效通信",Map.of());
        // Legacy port-specific incidents need positive recovery evidence too.
        if (bus.offline()==0 && bus.unknown()==0 && bus.online()>0) {
            String prefix = "BUS:"+id+":";
            for (String key : active) {
                if (key!=null && key.startsWith(prefix) && !key.equals(prefix+"1")) {
                    alerts.observe(key,null,false,"DTU",id,"","单管理口级联已全部恢复通信",Map.of());
                }
            }
        }
        observeInventory(buses,active.contains("CASCADE:"+id));
        for (var busGroup : buses) {
            // Missing REGISTER slots are already covered by the controller alert.
            var actual = busGroup.panels().stream()
                .filter(p -> !Boolean.TRUE.equals(p.get("register_missing"))).toList();
            if (actual.isEmpty()) continue;
            var item = actual.size()==busGroup.panels().size() ? busGroup : PanelMonitoring.summarize(actual);
            String key = "BUS:"+id+":"+Objects.requireNonNullElse(item.port(),0);
            // Wait for individual samples before attributing the aggregate deficit.
            if (item.panels().stream().anyMatch(p -> Boolean.TRUE.equals(p.get("awaiting_status")))) continue;
            var finding = analyze(item);
            if (finding==null) {
                if (busGroup.offline()==0 && active.contains(key)) alerts.observe(key,null,false,"DTU",id,"","全部配线架已恢复通信",Map.of());
                continue;
            }
            if (item.unknown()>0 && active.contains(key)) continue;
            String affected = item.panels().stream().filter(p -> !"ONLINE".equals(p.get("communication")))
                .map(p -> p.get("panel_id").toString()).collect(Collectors.joining("、"));
            String detail = item.panels().stream().filter(p -> Boolean.TRUE.equals(p.get("runtime_missing")))
                .map(p -> p.get("address")+"号最后在线 "+Objects.toString(p.get("last_online_at"),"无记录"))
                .collect(Collectors.joining("、"));
            alerts.observe(key,finding.type(),finding.critical(),"DTU",id,
                item.code()+" · "+(item.port()==null ? "未分配管理口" : "PORT-"+item.port())+" · "+finding.reason(),
                item.location()+" · 核查供电、接头与总线 · 影响 "+affected.substring(0,Math.min(700,affected.length()))
                    + (detail.isEmpty() ? "" : " · DTU 汇总与配线架上报核对 · "+detail),
                Map.of("ports",List.of(item)));
        }
    }

    private void observeInventory(List<PanelMonitoring.Bus> buses, boolean checkRecovery) {
        var cascade = PanelMonitoring.combine(buses);
        var summary = cascade.summary();
        long id = summary.dtuId();
        String key = "CASCADE:"+id;
        if (cascade.warning()!=null) {
            alerts.observe(key,"DTU_PANEL_MISMATCH",false,"DTU",id,
                summary.code()+" · RS-485 级联异常",cascade.warning(),Map.of("ports",buses));
        } else if (checkRecovery && summary.expected()!=null && summary.unknown()==0) {
            alerts.observe(key,null,false,"DTU",id,"","配线架数量和级联地址已核实",Map.of());
        }
    }

    @Scheduled(fixedDelayString="${app.monitor.check-ms:30000}")
    public void check() {
        Set<String> active = new HashSet<>(jdbc.queryForList("""
            select merge_key from alerts where source_type='DTU'
              and lifecycle_status in ('ACTIVE','ACKED','PROCESSING')
            """,String.class));
        var groups = monitoring.load(null).stream().collect(Collectors.groupingBy(PanelMonitoring.Bus::dtuId));
        groups.forEach((id,buses) -> evaluate(id,buses,active));
        for (var change : jdbc.queryForList("""
            select p.id,p.panel_id,p.dtu_id,c.kind,count(*) as changes,max(c.observed_at) as latest
            from panel_state_changes c join panel_runtime p on p.id=c.panel_row_id
            where p.active and p.communication<>'UNREACHABLE' and c.observed_at>now()-interval '5 minutes'
            group by p.id,p.panel_id,p.dtu_id,c.kind having c.kind='TOPOLOGY' or count(*)>=?
            """, Math.max(2,flapCount))) {
            boolean topology = "TOPOLOGY".equals(change.get("kind"));
            alerts.observe("CHANGE:"+change.get("kind")+":"+change.get("id"),
                topology ? "PANEL_TOPOLOGY" : "PANEL_FLAPPING",false,"DTU",((Number)change.get("dtu_id")).longValue(),
                change.get("panel_id")+(topology ? " 拓扑关系变化" : " 通信频繁异常"),"请核对现场拓扑与通信记录",change);
        }
        for (var stable : jdbc.queryForList("""
            select p.id,p.dtu_id from panel_runtime p join alerts a on a.merge_key='CHANGE:COMMUNICATION:'||p.id
            where a.lifecycle_status in ('ACTIVE','ACKED','PROCESSING') and p.communication='ONLINE'
                and p.last_success_at>a.last_seen_at and not exists (
                  select 1 from panel_state_changes c where c.panel_row_id=p.id and c.kind='COMMUNICATION'
                    and c.observed_at>now()-interval '5 minutes')
            """)) {
            alerts.observe("CHANGE:COMMUNICATION:"+stable.get("id"),null,false,"DTU",
                ((Number)stable.get("dtu_id")).longValue(),"","通信已稳定并收到新心跳",stable);
        }
    }
}
