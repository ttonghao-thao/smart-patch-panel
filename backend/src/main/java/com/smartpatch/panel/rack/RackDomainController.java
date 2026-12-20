package com.smartpatch.panel.rack;

import com.smartpatch.panel.nms.NmsOperationAuditService;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/dtu-management-domains")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class RackDomainController {
    private final JdbcTemplate jdbc;
    private final RackEventPublisher events;
    private final NmsOperationAuditService audit;

    @GetMapping
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String, Object> list(@RequestParam(required=false) Long buildingId,
                                    @RequestParam(required=false) Long dtuId,
                                    @RequestParam(defaultValue="1") int page,
                                    @RequestParam(required=false) Integer size) {
        if (page < 1 || (size != null && (size < 1 || size > 500))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "页码必须为正数，每页 1–500 个机柜");
        }
        var racks = jdbc.queryForList("""
            select r.*,coalesce(sw.switch_count,0) switch_count,coalesce(ip.direct_count,0) direct_count,
                   count(*) over() as total_count
            from rack_domains r left join (
                select rack_id,count(*) switch_count from devices where device_type='SWITCH' and status='ACTIVE' group by rack_id
            ) sw using(rack_id) left join (
                select rack_id,count(*) direct_count from planned_port_links where status='ACTIVE' and port_b_id is null group by rack_id
            ) ip using(rack_id) where r.status='ACTIVE' and (?::bigint is null or r.building_id=?)
                and (?::bigint is null or exists(select from dtu_rack_scope s where s.rack_id=r.rack_id and s.dtu_id=?))
            order by r.path,r.rack_id limit ? offset ?
            """, buildingId, buildingId, dtuId, dtuId, size, size == null ? 0L : (page-1L)*size);
        var ids = racks.stream().map(r -> (Long)r.get("rack_id")).toArray(Long[]::new);
        var members = jdbc.queryForList(
            "select * from dtu_rack_scope where rack_id=any(?) order by rack_id,dtu_id", (Object)ids);
        return Map.of("controllers", jdbc.queryForList("""
            select c.id,c.code,c.customer_id,c.online_status,c.device_id,d.rack_id,d.start_u,r.building_id,r.path,
                coalesce(o.controlled,0) controlled
            from dtu_controllers c left join devices d on d.id=c.device_id
            left join rack_location r on r.rack_id=d.rack_id
            left join (select dtu_id,count(*) controlled from panel_asset_ownership group by dtu_id) o on o.dtu_id=c.id
            where not c.archived and (?::bigint is null or c.id=?) order by c.code,c.id
            """, dtuId, dtuId), "members", members, "racks", racks);
    }

    public record Change(List<Long> rackIds, String action) {}

    @PutMapping("/{dtuId}/racks")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    public void change(@PathVariable Long dtuId, @RequestBody Change change, Principal operator) {
        if (change.rackIds() == null || change.rackIds().isEmpty() || change.rackIds().size() > 100
            || change.rackIds().stream().anyMatch(java.util.Objects::isNull)
            || change.action() == null || !List.of("ADD","REMOVE","DEFAULT","CLEAR").contains(change.action())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择操作与 1–100 个机柜");
        }
        for (Long rack : change.rackIds().stream().distinct().sorted().toList()) {
            if (jdbc.queryForList("select id from racks where id=? for update", rack).isEmpty()) {
                throw conflict("机柜已不存在");
            }
            String action = change.action();
            if ("ADD".equals(action) || "DEFAULT".equals(action)) {
                var customers = jdbc.queryForList("""
                    select c.customer_id from dtu_controllers c join devices d on d.id=c.device_id
                    join rack_location host on host.rack_id=d.rack_id and host.status='ACTIVE'
                    join rack_location target on target.building_id=host.building_id and target.status='ACTIVE'
                    where c.id=? and not c.archived and target.rack_id=?
                    and not exists(select from rack_customers k where k.rack_id in (host.rack_id,target.rack_id)
                        and k.customer_id<>c.customer_id) for share of c,d
                    """, String.class, dtuId, rack);
                if (customers.size()!=1) throw conflict("请确认 DTU 已上架、未归档，且机柜与 DTU 同楼栋、同客户");
                boolean manual = "ADD".equals(action);
                if (!manual) {
                    if (jdbc.queryForList("select 1 from dtu_rack_scope where rack_id=? and dtu_id=?", rack,dtuId).isEmpty()) {
                        throw conflict("只能选择当前有效关联作为默认域");
                    }
                    jdbc.update("update dtu_rack_relations set is_default=false,updated_at=now() where rack_id=? and is_default",rack);
                }
                jdbc.update("""
                    insert into dtu_rack_relations(rack_id,dtu_id,customer_id,manual_enabled,is_default)
                    values(?,?,?,?,?) on conflict(dtu_id,rack_id) do update set
                    manual_enabled=dtu_rack_relations.manual_enabled or excluded.manual_enabled,
                    is_default=dtu_rack_relations.is_default or excluded.is_default,updated_at=now()
                    """,rack,dtuId,customers.get(0),manual,!manual);
            } else if ("REMOVE".equals(action)) {
                jdbc.update("""
                    update dtu_rack_relations set manual_enabled=false,updated_at=now(),
                    is_default=is_default and exists(select from dtu_rack_scope where rack_id=? and dtu_id=? and sources<>'MANUAL')
                    where rack_id=? and dtu_id=? and manual_enabled
                    """,rack,dtuId,rack,dtuId);
            } else {
                jdbc.update("update dtu_rack_relations set is_default=false,updated_at=now() where rack_id=? and dtu_id=?",rack,dtuId);
            }
            jdbc.update("delete from dtu_rack_relations where rack_id=? and not manual_enabled and not is_default",rack);
            audit.log(operator.getName(),"RACK_DOMAIN_"+action,"RACK",rack,Map.of("dtuId",dtuId),"SUCCESS","管理范围已更新");
            events.publishAfterCommit(rack,"RACK_STATUS_SNAPSHOT",Map.of("rackId",rack));
        }
    }

    private ResponseStatusException conflict(String reason) {
        return new RackConflictException(reason);
    }
}
