package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.InfoPointMapper;
import com.smartpatch.panel.model.entity.InfoPoint;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/info-points")
@RequiredArgsConstructor
public class InfoPointController extends BaseCrudController<InfoPoint> {

    private final InfoPointMapper infoPointMapper;
    private final JdbcTemplate jdbcTemplate;

    @Override
    protected BaseMapper<InfoPoint> getMapper() {
        return infoPointMapper;
    }

    @Override
    @GetMapping
    public IPage<InfoPoint> page(
        @RequestParam(defaultValue = "1") long current,
        @RequestParam(defaultValue = "10") long size
    ) {
        HttpServletRequest request = currentRequest();
        Long roomId = longParam(request, "roomId");
        Long floorId = longParam(request, "floorId");
        String keyword = request == null ? null : request.getParameter("keyword");
        QueryWrapper<InfoPoint> wrapper = new QueryWrapper<InfoPoint>().orderByDesc("id");
        if (roomId != null) {
            wrapper.eq("room_id", roomId);
        }
        if (floorId != null) {
            wrapper.eq("floor_id", floorId);
        }
        if (StringUtils.hasText(keyword)) {
            String like = keyword.trim();
            wrapper.and(query -> query
                .like("code", like)
                .or()
                .like("name", like)
                .or()
                .like("location", like)
                .or()
                .like("remark", like)
            );
        }
        IPage<InfoPoint> page = infoPointMapper.selectPage(new Page<>(current, size), wrapper);
        fillProfiles(page.getRecords());
        return page;
    }

    @Override
    @PostMapping
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public InfoPoint create(@Valid @RequestBody InfoPoint entity) {
        normalizePoint(entity);
        validateCreate(entity);
        infoPointMapper.insert(entity);
        upsertProfile(entity);
        return hydrate(entity);
    }

    @PostMapping("/operation")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> createPoint(@RequestBody Map<String, Object> payload) {
        return toDetailMap(create(toPoint(payload)));
    }

    @Override
    @PutMapping("/{id}")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public InfoPoint update(@PathVariable Long id, @Valid @RequestBody InfoPoint entity) {
        InfoPoint existing = infoPointMapper.selectById(id);
        if (existing == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        String existingMac = existingMacAddress(id);
        entity.setId(id);
        entity.setCode(existing.getCode());
        if (StringUtils.hasText(existingMac)) {
            entity.setMacAddress(existingMac);
        } else if (macExists(entity.getMacAddress(), id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MAC地址已存在");
        }
        normalizePoint(entity);
        int updated = infoPointMapper.updateById(entity);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        upsertProfile(entity);
        return hydrate(infoPointMapper.selectById(id));
    }

    public Map<String, Object> updatePoint(Long id, Map<String, Object> payload) {
        return toDetailMap(update(id, toPoint(payload)));
    }

    @GetMapping("/room-summary")
    public Map<String, Object> roomSummary(@RequestParam Long floorId, @RequestParam Long roomId) {
        List<Map<String, Object>> records = roomInfoPoints(floorId, roomId);
        return Map.of(
            "floorId", floorId,
            "roomId", roomId,
            "count", records.size(),
            "names", records.stream().map(item -> String.valueOf(item.getOrDefault("name", item.get("code")))).toList(),
            "records", records
        );
    }

    @GetMapping("/{id}/operation-detail")
    public Map<String, Object> operationDetail(@PathVariable Long id) {
        List<Map<String, Object>> details = detailRows(id);
        if (details.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Info point not found");
        }
        Map<String, Object> point = details.get(0);
        List<Map<String, Object>> relations = relationRows(id);
        List<Map<String, Object>> staticNodes = staticLinkRows(id);
        Map<String, Object> topology = topology(point, relations, staticNodes);
        return Map.of(
            "point", point,
            "topology", topology,
            "relations", relations,
            "staticNodes", staticNodes
        );
    }

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest();
        }
        return null;
    }

    private Long longParam(HttpServletRequest request, String name) {
        if (request == null || !StringUtils.hasText(request.getParameter(name))) {
            return null;
        }
        return Long.parseLong(request.getParameter(name));
    }

    private void normalizePoint(InfoPoint point) {
        point.setCode(required(point.getCode(), "编号不能为空"));
        point.setMacAddress(required(point.getMacAddress(), "MAC地址不能为空"));
        if (!StringUtils.hasText(point.getName())) {
            point.setName(point.getCode());
        } else {
            point.setName(point.getName().trim());
        }
        point.setLocation(trim(point.getLocation()));
        point.setPointType(trim(point.getPointType()));
        point.setImportanceLevel(normalizeEnum(point.getImportanceLevel(), "NORMAL"));
        point.setServiceType(normalizeEnum(point.getServiceType(), "DATA"));
        point.setStatus(normalizeEnum(point.getStatus(), "ACTIVE"));
        point.setDepartment(trim(point.getDepartment()));
        point.setPersonName(trim(point.getPersonName()));
        point.setPhone(trim(point.getPhone()));
        point.setIpAddress(trim(point.getIpAddress()));
        point.setMacAddress(point.getMacAddress().trim());
    }

    private void validateCreate(InfoPoint point) {
        QueryWrapper<InfoPoint> wrapper = new QueryWrapper<InfoPoint>().eq("code", point.getCode());
        if (infoPointMapper.selectCount(wrapper) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "信息点编号已存在");
        }
        if (macExists(point.getMacAddress(), null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MAC地址已存在");
        }
    }

    private boolean macExists(String macAddress, Long excludeInfoPointId) {
        if (!StringUtils.hasText(macAddress)) {
            return false;
        }
        Long count = excludeInfoPointId == null
            ? jdbcTemplate.queryForObject(
                "select count(*) from info_point_profiles where lower(mac_address) = lower(?)",
                Long.class,
                macAddress
            )
            : jdbcTemplate.queryForObject(
                "select count(*) from info_point_profiles where lower(mac_address) = lower(?) and info_point_id <> ?",
                Long.class,
                macAddress,
                excludeInfoPointId
            );
        return count != null && count > 0;
    }

    private void upsertProfile(InfoPoint point) {
        String searchText = String.join(" ",
            safe(point.getCode()),
            safe(point.getName()),
            safe(point.getLocation()),
            safe(point.getMacAddress()),
            safe(point.getIpAddress()),
            safe(point.getDepartment()),
            safe(point.getPersonName()),
            safe(point.getPhone())
        );
        jdbcTemplate.update(
            """
                insert into info_point_profiles(info_point_id, person_name, phone, department, ip_address, mac_address, search_text)
                values (?, ?, ?, ?, ?, ?, ?)
                on conflict (info_point_id)
                do update set person_name = excluded.person_name,
                              phone = excluded.phone,
                              department = excluded.department,
                              ip_address = excluded.ip_address,
                              search_text = excluded.search_text,
                              updated_at = now()
                """,
            point.getId(),
            point.getPersonName(),
            point.getPhone(),
            point.getDepartment(),
            point.getIpAddress(),
            point.getMacAddress(),
            searchText
        );
    }

    private InfoPoint hydrate(InfoPoint point) {
        if (point == null) {
            return null;
        }
        fillProfiles(List.of(point));
        return point;
    }

    private void fillProfiles(List<InfoPoint> points) {
        if (points.isEmpty()) {
            return;
        }
        List<Long> ids = points.stream().map(InfoPoint::getId).toList();
        String placeholders = String.join(",", ids.stream().map(id -> "?").toList());
        List<Map<String, Object>> profiles = jdbcTemplate.queryForList(
            "select info_point_id, person_name, phone, department, ip_address, mac_address from info_point_profiles where info_point_id in (" + placeholders + ")",
            ids.toArray()
        );
        Map<Long, Map<String, Object>> byPointId = new java.util.HashMap<>();
        profiles.forEach(profile -> byPointId.put(number(profile.get("info_point_id")), profile));
        points.forEach(point -> {
            Map<String, Object> profile = byPointId.get(point.getId());
            if (profile != null) {
                point.setPersonName(string(profile.get("person_name")));
                point.setPhone(string(profile.get("phone")));
                point.setDepartment(string(profile.get("department")));
                point.setIpAddress(string(profile.get("ip_address")));
                point.setMacAddress(string(profile.get("mac_address")));
            }
        });
    }

    private List<Map<String, Object>> roomInfoPoints(Long floorId, Long roomId) {
        return jdbcTemplate.queryForList(
            """
                select ip.id,
                       ip.code,
                       ip.name,
                       ip.location,
                       ip.importance_level as "importanceLevel",
                       ip.service_type as "serviceType",
                       profile.department,
                       profile.person_name as "personName",
                       profile.mac_address as "macAddress",
                       profile.ip_address as "ipAddress",
                       profile.phone
                from info_points ip
                left join info_point_profiles profile on profile.info_point_id = ip.id
                where ip.floor_id = ?
                  and ip.room_id = ?
                order by ip.id
                """,
            floorId,
            roomId
        );
    }

    private List<Map<String, Object>> relationRows(Long infoPointId) {
        return jdbcTemplate.queryForList(
            """
                select r.id as "relationId",
                       r.relation_code as "relationCode",
                       r.relation_status as "relationStatus",
                       coalesce(sw.switch_name, sw.switch_code) as "switchName",
                       coalesce(sp.if_name, sp.port_no, sp.if_descr) as "switchPort",
                       coalesce(pp.panel_name, pp.panel_code) as "patchPanelName",
                       coalesce(ppp.port_label, ppp.port_no::varchar) as "patchPanelPort"
                from nms_port_relations r
                left join nms_switches sw on sw.id = r.switch_id
                left join nms_switch_ports sp on sp.id = r.switch_port_id
                left join nms_patch_panels pp on pp.id = r.patch_panel_id
                left join nms_patch_panel_ports ppp on ppp.id = r.patch_panel_port_id
                where r.info_point_id = ?
                order by r.updated_at desc, r.id desc
                limit 1
                """,
            infoPointId
        );
    }

    private List<Map<String, Object>> staticLinkRows(Long infoPointId) {
        return jdbcTemplate.queryForList(
            """
                select sl.id as "staticLinkId",
                       sl.link_code as "staticLinkCode",
                       sl.name as "staticLinkName",
                       n.node_order as "nodeOrder",
                       n.node_type as "nodeType",
                       n.label
                from static_links sl
                left join static_link_nodes n on n.static_link_id = sl.id
                where sl.info_point_id = ?
                order by sl.id desc, n.node_order
                """,
            infoPointId
        );
    }

    private Map<String, Object> topology(
        Map<String, Object> point,
        List<Map<String, Object>> relations,
        List<Map<String, Object>> staticNodes
    ) {
        Map<String, Object> relation = relations.isEmpty() ? Map.of() : relations.get(0);
        String switchPort = firstText(relation.get("switchPort"));
        String patchPort = firstText(relation.get("patchPanelPort"));
        String switchName = firstText(relation.get("switchName"));
        String patchPanelName = firstText(relation.get("patchPanelName"));
        String infoPointName = firstText(point.get("name"), point.get("code"), labelOf(staticNodes, "INFO_POINT"));
        String relationStatus = firstText(relation.get("relationStatus"), "UNKNOWN");
        boolean hasSwitch = !switchName.isBlank() || !switchPort.isBlank();
        boolean hasPatchPanel = !patchPanelName.isBlank() || !patchPort.isBlank();
        boolean hasInfoPoint = !infoPointName.isBlank();
        boolean hasTopology = hasSwitch || hasPatchPanel;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("switchName", switchName);
        result.put("switchPort", switchPort);
        result.put("patchPanelName", patchPanelName);
        result.put("patchPanelPort", patchPort);
        result.put("infoPointName", infoPointName);
        result.put("relationStatus", relationStatus);
        result.put("hasSwitch", hasSwitch);
        result.put("hasPatchPanel", hasPatchPanel);
        result.put("hasInfoPoint", hasInfoPoint);
        result.put("switchToPatchOk", hasSwitch && hasPatchPanel);
        result.put("patchToInfoPointOk", hasPatchPanel && hasInfoPoint);
        result.put("hasTopology", hasTopology);
        if (!staticNodes.isEmpty()) {
            result.put("staticLinkCode", firstText(staticNodes.get(0).get("staticLinkCode")));
            result.put("staticLinkName", firstText(staticNodes.get(0).get("staticLinkName")));
        }
        if (!relations.isEmpty()) {
            result.put("relationId", relation.get("relationId"));
            result.put("relationCode", firstText(relation.get("relationCode")));
        }
        return result;
    }

    private String labelOf(List<Map<String, Object>> rows, String nodeType) {
        return rows.stream()
            .filter(row -> nodeType.equalsIgnoreCase(string(row.get("nodeType"))))
            .map(row -> string(row.get("label")))
            .filter(StringUtils::hasText)
            .findFirst()
            .orElse("");
    }

    private String firstText(Object... values) {
        for (Object value : values) {
            String text = string(value).trim();
            if (!text.isBlank()) {
                return text;
            }
        }
        return "";
    }

    private String existingMacAddress(Long id) {
        List<Map<String, Object>> records = detailRows(id);
        if (records.isEmpty()) {
            return "";
        }
        return string(records.get(0).get("macAddress"));
    }

    private Map<String, Object> toDetailMap(InfoPoint point) {
        List<Map<String, Object>> records = detailRows(point.getId());
        if (records.isEmpty()) {
            return new LinkedHashMap<>(Map.of("id", point.getId(), "code", point.getCode(), "name", point.getName()));
        }
        return records.get(0);
    }

    private List<Map<String, Object>> detailRows(Long id) {
        return jdbcTemplate.queryForList(
            """
                select ip.id,
                       ip.floor_id as "floorId",
                       ip.room_id as "roomId",
                       ip.map_asset_id as "mapAssetId",
                       ip.code,
                       ip.name,
                       ip.location,
                       ip.point_type as "pointType",
                       ip.importance_level as "importanceLevel",
                       ip.service_type as "serviceType",
                       ip.x_percent as "xPercent",
                       ip.y_percent as "yPercent",
                       ip.status,
                       ip.remark,
                       profile.department,
                       profile.person_name as "personName",
                       profile.mac_address as "macAddress",
                       profile.ip_address as "ipAddress",
                       profile.phone
                from info_points ip
                left join info_point_profiles profile on profile.info_point_id = ip.id
                where ip.id = ?
                """,
            id
        );
    }

    private InfoPoint toPoint(Map<String, Object> payload) {
        InfoPoint point = new InfoPoint();
        point.setFloorId(longValue(payload.get("floorId")));
        point.setRoomId(longValue(payload.get("roomId")));
        point.setMapAssetId(longValue(payload.get("mapAssetId")));
        point.setCode(string(payload.get("code")));
        point.setName(string(payload.get("name")));
        point.setLocation(string(payload.get("location")));
        point.setPointType(string(payload.get("pointType")));
        point.setImportanceLevel(string(payload.get("importanceLevel")));
        point.setServiceType(string(payload.get("serviceType")));
        point.setXPercent(decimal(payload.get("xPercent")));
        point.setYPercent(decimal(payload.get("yPercent")));
        point.setStatus(string(payload.get("status")));
        point.setRemark(string(payload.get("remark")));
        point.setMacAddress(string(payload.get("macAddress")));
        point.setIpAddress(string(payload.get("ipAddress")));
        point.setDepartment(string(payload.get("department")));
        point.setPersonName(string(payload.get("personName")));
        point.setPhone(string(payload.get("phone")));
        return point;
    }

    private String required(String value, String message) {
        if (!StringUtils.hasText(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
        return value.trim();
    }

    private String normalizeEnum(String value, String fallback) {
        return StringUtils.hasText(value) ? value.trim().toUpperCase() : fallback;
    }

    private String trim(String value) {
        return StringUtils.hasText(value) ? value.trim() : "";
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String string(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private Long longValue(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        return value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
    }

    private Long number(Object value) {
        return value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
    }

    private BigDecimal decimal(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        return value instanceof BigDecimal decimal ? decimal : new BigDecimal(String.valueOf(value));
    }
}
