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

    record Boundary(Integer lastOnline, int firstAffected, int end, List<Integer> registrationGaps,
                    List<Integer> runtimeGaps) {}

    record Finding(String type, boolean critical, String reason, Boundary boundary) {
        Finding(String type, boolean critical, String reason) {
            this(type,critical,reason,null);
        }
    }

    private static String panelLabel(Map<String,Object> row) {
        String panel = Objects.toString(row.get("panel_id"),"");
        if (row.get("panel_rack")!=null) panel += "（"+row.get("panel_rack")+"）";
        return row.get("position")==null ? panel : "位置 " + row.get("position") + (panel.isEmpty() ? "" : " " + panel);
    }

    private static List<Integer> positions(List<Map<String,Object>> rows,String flag) {
        return rows.stream().filter(row -> Boolean.TRUE.equals(row.get(flag)))
            .map(row -> (Integer)row.get("position")).toList();
    }

    private static String describe(Boundary boundary, PanelMonitoring.Bus bus) {
        var rows = PanelMonitoring.physicalOrder(bus);
        int last = boundary.lastOnline();
        int first = boundary.firstAffected();
        var downstream = rows.subList(first,rows.size());
        String affected = downstream.stream().limit(4).map(CascadeMonitor::panelLabel).collect(Collectors.joining("、"));
        if (downstream.size()>4) affected += " 等 " + downstream.size() + " 台，至位置 " + boundary.end();
        String evidence = boundary.registrationGaps().isEmpty() ? "" : "，注册缺报位置 " + boundary.registrationGaps();
        if (!boundary.runtimeGaps().isEmpty()) evidence += "，运行缺报位置 " + boundary.runtimeGaps();
        return bus.code() + " 共 " + rows.size() + " 台，在线 " + bus.online() + " 台，离线 " + bus.offline()
            + " 台。最后正常 " + panelLabel(rows.get(last-1)) + "，首个异常 " + panelLabel(rows.get(first-1))
            + "。优先检查位置 " + last + " 至位置 " + first + " 之间的线缆、接口及位置 " + first
            + " 的供电和设备状态。下游可能受影响：" + affected + "。恢复上游通信后复核下游。"
            + (evidence.isEmpty() ? "依据逐台通信状态。" : "依据 DTU 观测" + evidence + "。")
            + (bus.location()==null || bus.location().isBlank() ? "" : "安装区域：" + bus.location());
    }

    record FirstHop(String status, String summary, String scope, List<String> steps) {}

    private static FirstHop firstHop(PanelMonitoring.Bus bus, Boundary boundary) {
        String status = Objects.toString(bus.controller().rs485Status(),"unknown");
        String scope = boundary==null ? "级联位置不完整或重复，请先核对 DTU 注册映射，无法指定首台设备"
            : "DTU 管理口至" + panelLabel(PanelMonitoring.physicalOrder(bus).get(0)) +
              (boundary.end()>1 ? "，下游受影响 " + (boundary.end()-1) + " 台" : "，仅下联 1 台");
        String priority = switch (status) {
            case "error" -> "RS-485 上报异常，优先检查 DTU 管理口、总线接线及下联设备是否引起短路";
            case "busy" -> "RS-485 上报忙碌，优先检查 DTU 轮询、通信冲突及下联设备是否持续占用总线";
            case "normal" -> "RS-485 上报正常，优先检查首台配线架的供电、指示灯及首段线缆";
            default -> "RS-485 状态未知或已过期，先查询 DTU 最新状态并核对现场供电";
        };
        long gaps = bus.panels().stream().filter(p -> Boolean.TRUE.equals(p.get("register_missing"))).count();
        long silent = bus.panels().stream().filter(p -> Boolean.TRUE.equals(p.get("runtime_missing"))).count();
        String summary = bus.code()+" 在线，下联 "+bus.offline()+" 台均显示离线"
            + (gaps==0 ? "" : "，其中注册缺报 "+gaps+" 台")
            + (silent==0 ? "" : "，其中运行缺报 "+silent+" 台");
        String next = "normal".equals(status)
            ? "检查 DTU 管理口和首段线缆两端的接头，确认连接可靠"
            : "检查首段线缆两端接头及首台配线架的供电和运行状态";
        return new FirstHop(status,summary,scope,List.of(priority,next,
            "按现场维护规范隔离下联，先换用已确认正常的线缆，再单接已确认正常的配线架验证管理口",
            "首段通信恢复后逐段接回并复核设备状态"));
    }

    private static Finding wholeChain(PanelMonitoring.Bus bus) {
        var rows = PanelMonitoring.physicalOrder(bus);
        Boundary boundary = rows.isEmpty() ? null : new Boundary(null,1,rows.size(),
            positions(rows,"register_missing"),positions(rows,"runtime_missing"));
        boolean missing = bus.panels().stream().allMatch(p -> Boolean.TRUE.equals(p.get("register_missing")));
        String reason = missing ? "配线架全部注册缺报，疑似全链路中断" : "配线架全部离线，疑似全链路中断";
        return new Finding("DTU_PORT_OFFLINE",true,reason,boundary);
    }

    private void reportFirstHop(PanelMonitoring.Bus bus,String key,Finding finding) {
        var boundary = finding.boundary();
        var diagnosis = firstHop(bus,boundary);
        String content = diagnosis.summary()
            + "。排查范围为"+diagnosis.scope()+"。"+String.join("。",diagnosis.steps())+"。具体故障原因需现场确认。";
        Map<String,Object> evidence = new LinkedHashMap<>();
        evidence.put("ports",List.of(bus));
        evidence.put("firstHop",diagnosis);
        if (boundary!=null) evidence.put("cascadeBoundary",boundary);
        alerts.observe(key,finding.type(),finding.critical(),"DTU",bus.dtuId(),
            bus.code()+" · "+finding.reason(),content,evidence);
    }

    static Finding analyze(PanelMonitoring.Bus bus) {
        var rows = bus.panels();
        if (rows.isEmpty() || !"ONLINE".equals(bus.dtuStatus())) return null;
        if (bus.unknown()>0) return new Finding("MONITOR_STALE",false,"监控数据不足或已过期，暂不判断故障");
        if (bus.offline()==0) {
            if ("error".equals(bus.controller().rs485Status()))
                return new Finding("RS485_STATUS_ERROR",false,"RS-485 上报异常，配线架仍在线");
            return null;
        }
        if (bus.port()!=null && bus.offline()==rows.size()
            && (bus.expected()==null || bus.expected()==rows.size())) return wholeChain(bus);
        if (bus.offline()==1) {
            for (var row : rows) {
                if (Boolean.TRUE.equals(row.get("runtime_missing"))) {
                    return new Finding("PANEL_OFFLINE",false,panelLabel(row)+" 离线");
                }
            }
        }
        if (bus.offline()==1) {
            var offline = rows.stream().filter(p -> "OFFLINE".equals(p.get("communication"))).findFirst().orElseThrow();
            return new Finding("PANEL_OFFLINE",false,panelLabel(offline)+" 离线，疑似单配线架异常");
        }
        rows = PanelMonitoring.physicalOrder(bus);
        if (rows.isEmpty()) return new Finding("PANEL_MULTIPLE",false,"多设备通信异常，级联位置不完整或重复");
        int first = (int)bus.online();
        if (first>0 && rows.subList(first,rows.size()).stream().allMatch(r -> "OFFLINE".equals(r.get("communication")))) {
            var boundary = new Boundary(first,first+1,rows.size(),positions(rows,"register_missing"),positions(rows,"runtime_missing"));
            String reason = (boundary.registrationGaps().isEmpty() ? "" : "含注册缺报，")
                + "疑似级联通信中断，首个异常 " + panelLabel(rows.get(first)) + "，连续 " + bus.offline() + " 台离线";
            return new Finding("CASCADE_INTERRUPTED",true,reason,boundary);
        }
        return new Finding("PANEL_MULTIPLE",false,"多设备离线，检查总线通信质量");
    }

    @TransactionalEventListener(condition = "#root.args[0].type() == 'DTU_REGISTER' || "
        + "#root.args[0].type() == 'DTU_STATUS' || #root.args[0].type() == 'PANEL_STATUS'")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onObservation(PortOverviewChanged event) {
        long id = event.dtuId();
        if (!"DTU_REGISTER".equals(event.type()) && !Boolean.TRUE.equals(jdbc.queryForObject("""
            select exists(select 1 from dtu_controllers where id=? and (panel_offline>0 or rs485_status='error'))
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
        observeBus(bus,active);
    }

    private void observeBus(PanelMonitoring.Bus bus,Set<String> active) {
        long id = bus.dtuId();
        String key = "BUS:"+id+":"+Objects.requireNonNullElse(bus.port(),0);
        var diagnosis = analyze(bus);
        var actual = bus.panels().stream().filter(p -> !Boolean.TRUE.equals(p.get("register_missing"))).toList();
        boolean hasGaps = actual.size()!=bus.panels().size();
        boolean whole = diagnosis!=null && "DTU_PORT_OFFLINE".equals(diagnosis.type());
        boolean tail = diagnosis!=null && "CASCADE_INTERRUPTED".equals(diagnosis.type());
        boolean tracked = active.contains(key);
        // A stale upstream sample cannot resolve a known interruption or prove a second fault.
        if (tracked && hasGaps && bus.unknown()>0) return;
        boolean remainingGap = tracked && hasGaps && bus.offline()==1 && bus.online()>0
            && Boolean.TRUE.equals(bus.panels().get(bus.panels().size()-1).get("register_missing"))
            && !PanelMonitoring.physicalOrder(bus).isEmpty();
        boolean covered = hasGaps && (whole || tail || remainingGap)
            && bus.panels().stream().noneMatch(p -> Boolean.TRUE.equals(p.get("register_excess")));
        if (covered) {
            if (active.contains("CASCADE:"+id)) alerts.observe("CASCADE:"+id,null,false,"DTU",id,"",
                "注册缺报已纳入总线故障跟踪",Map.of());
        } else {
            observeInventory(List.of(bus),active.contains("CASCADE:"+id));
        }
        if (whole) {
            reportFirstHop(bus,key,diagnosis);
            return;
        }
        if (tail) {
            alerts.observe(key,diagnosis.type(),diagnosis.critical(),"DTU",id,
                bus.code()+" · "+diagnosis.reason(),describe(diagnosis.boundary(),bus),
                Map.of("ports",List.of(bus),"cascadeBoundary",diagnosis.boundary()));
            return;
        }
        if (remainingGap) {
            String label = panelLabel(bus.panels().get(bus.panels().size()-1));
            alerts.observe(key,"PANEL_OFFLINE",false,"DTU",id,bus.code()+" · "+label+" 注册缺报",
                "上游在线，"+label+" 仍注册缺报，请核查末端连接与供电",Map.of("ports",List.of(bus)));
            return;
        }
        if (actual.isEmpty()) return;
        var item = actual.size()==bus.panels().size() ? bus : PanelMonitoring.summarize(actual);
        // Wait for individual samples before attributing the aggregate deficit.
        if (item.panels().stream().anyMatch(p -> Boolean.TRUE.equals(p.get("awaiting_status")))) return;
        var finding = item==bus ? diagnosis : analyze(item);
        if (!hasGaps && finding!=null && "RS485_STATUS_ERROR".equals(finding.type())) {
            alerts.observe(key,finding.type(),false,"DTU",id,bus.code()+" · "+finding.reason(),
                "DTU 上报 RS-485 异常，当前 "+bus.online()+" 台配线架均在线。请检查管理口、总线接线和轮询记录。",
                Map.of("ports",List.of(bus)));
            return;
        }
        if (finding==null || (hasGaps && item.offline()==0 && item.unknown()==0)) {
            if (!tracked) return;
            boolean statusAlert = Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from alerts where merge_key=? and alert_type='RS485_STATUS_ERROR'
                  and lifecycle_status in ('ACTIVE','ACKED','PROCESSING'))
                """,Boolean.class,key));
            if (statusAlert && !"normal".equals(bus.controller().rs485Status())) return;
            String recovery = statusAlert ? "DTU 已重新上报 RS-485 正常" : "全部配线架已恢复通信";
            if (hasGaps) recovery = "下游通信已恢复，剩余注册缺报由级联核对告警跟踪";
            alerts.observe(key,null,false,"DTU",id,"",recovery,Map.of());
            return;
        }
        if (item.unknown()>0 && tracked) return;
        String affected = item.panels().stream().filter(p -> !"ONLINE".equals(p.get("communication")))
            .map(p -> panelLabel(p)).collect(Collectors.joining("、"));
        String detail = item.panels().stream().filter(p -> Boolean.TRUE.equals(p.get("runtime_missing")))
            .map(p -> p.get("panel_id")+" 最后在线 "+Objects.toString(p.get("last_online_at"),"无记录"))
            .collect(Collectors.joining("、"));
        alerts.observe(key,finding.type(),finding.critical(),"DTU",id,
            item.code()+" · "+(item.port()==null ? "未分配管理口" : "PORT-"+item.port())+" · "+finding.reason(),
            item.location()+" · 核查供电、接头与总线 · 影响 "+affected.substring(0,Math.min(700,affected.length()))
                + (detail.isEmpty() ? "" : " · DTU 汇总与配线架上报核对 · "+detail),
            Map.of("ports",List.of(item)));
    }

    private void observeInventory(List<PanelMonitoring.Bus> buses, boolean checkRecovery) {
        var cascade = PanelMonitoring.combine(buses);
        var summary = cascade.summary();
        long id = summary.dtuId();
        String key = "CASCADE:"+id;
        if (cascade.warning()!=null && !PanelMonitoring.numberingOnly(summary)) {
            alerts.observe(key,"DTU_PANEL_MISMATCH",false,"DTU",id,
                summary.code()+" · RS-485 级联异常",cascade.warning(),Map.of("ports",buses));
        } else if (checkRecovery && summary.expected()!=null && summary.unknown()==0) {
            alerts.observe(key,null,false,"DTU",id,"","配线架数量与级联通信异常已解除",Map.of());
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
