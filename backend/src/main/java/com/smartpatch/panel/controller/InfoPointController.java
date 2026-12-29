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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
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
@PreAuthorize("isAuthenticated()")
public class InfoPointController extends BaseCrudController<InfoPoint> {

    private static final Pattern INFO_POINT_ID = Pattern.compile("^[A-Za-z0-9-]+$");
    private static final Set<String> SERVICE_TYPES = Set.of(
        "DATA", "VOICE", "ACCESS_CONTROL", "SURVEILLANCE", "AP", "PRINTER", "OTHER"
    );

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
        Long infoPointId = longParam(request, "infoPointId");
        Long floorId = longParam(request, "floorId");
        String keyword = request == null ? null : request.getParameter("keyword");
        String serviceType = request == null ? null : request.getParameter("serviceType");
        QueryWrapper<InfoPoint> wrapper = new QueryWrapper<InfoPoint>().orderByDesc("id");
        if (roomId != null) {
            wrapper.eq("room_id", roomId);
        }
        if (infoPointId != null) {
            wrapper.eq("id", infoPointId);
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
                .or().apply(ResourceSearch.POINT_FILTER, like)
            );
        }
        if (StringUtils.hasText(serviceType)) {
            wrapper.eq("service_type", serviceType);
        }
        IPage<InfoPoint> page = infoPointMapper.selectPage(new Page<>(current, size), wrapper);
        fillProfiles(page.getRecords());
        fillLocations(page.getRecords());
        return page;
    }

    @Override
    @PostMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public InfoPoint create(@Valid @RequestBody InfoPoint entity) {
        normalizePoint(entity, null);
        validateCreate(entity);
        infoPointMapper.insert(entity);
        upsertProfile(entity);
        assignInitialFloorMapPosition(entity);
        return hydrate(entity);
    }

    @PostMapping("/map-marker")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public InfoPoint createMapMarker(@RequestBody Map<String, Object> payload) {
        Long floorId = longValue(payload.get("floorId"));
        Long roomId = longValue(payload.get("roomId"));
        Long mapAssetId = longValue(payload.get("mapAssetId"));
        if (floorId == null || roomId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择信息点所在的楼层和房间");
        }
        if (mapAssetId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择信息点所在的楼层地图");
        }
        BigDecimal xPercent = requiredPercent(payload.get("xPercent"), "X 坐标");
        BigDecimal yPercent = requiredPercent(payload.get("yPercent"), "Y 坐标");
        validateMapAsset(floorId, mapAssetId);

        String code = required(string(payload.get("code")), "信息点ID不能为空");
        if (!INFO_POINT_ID.matcher(code).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "信息点ID仅支持英文字母、数字和短横线");
        }
        InfoPoint existing = infoPointMapper.selectOne(new QueryWrapper<InfoPoint>().eq("code", code));
        if (existing != null) {
            boolean sameLocation = floorId.equals(existing.getFloorId()) && roomId.equals(existing.getRoomId());
            boolean missingPosition = existing.getXPercent() == null || existing.getYPercent() == null;
            if (!sameLocation || !missingPosition) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "信息点编号已存在");
            }
            persistMapPosition(existing.getId(), mapAssetId, xPercent, yPercent);
            existing.setMapAssetId(mapAssetId);
            existing.setXPercent(xPercent);
            existing.setYPercent(yPercent);
            return hydrate(existing);
        }

        InfoPoint created = create(toPoint(payload));
        persistMapPosition(created.getId(), mapAssetId, xPercent, yPercent);
        created.setMapAssetId(mapAssetId);
        created.setXPercent(xPercent);
        created.setYPercent(yPercent);
        return created;
    }

    @GetMapping("/options")
    public Map<String, Object> options(@RequestParam(required = false) Long infoPointId,
                                       @RequestParam(required = false) String keyword) {
        QueryWrapper<InfoPoint> query = new QueryWrapper<InfoPoint>().select("id", "code", "location");
        if (infoPointId != null) {
            query.eq("id", infoPointId);
        } else if (StringUtils.hasText(keyword)) {
            query.and(q -> q.like("code", keyword.trim()).or().like("location", keyword.trim()));
        }
        return Map.of("records", infoPointMapper.selectMaps(query.orderByDesc("id").last("limit 50")));
    }

    @GetMapping("/map-markers")
    public List<Map<String, Object>> mapMarkers(@RequestParam Long floorId) {
        return jdbcTemplate.queryForList(
            """
                select ip.id,
                       ip.floor_id as "floorId",
                       ip.room_id as "roomId",
                       ip.map_asset_id as "mapAssetId",
                       ip.code,
                       ip.name,
                       ip.name as "hostName",
                       ip.x_percent as "xPercent",
                       ip.y_percent as "yPercent",
                       ip.status,
                       profile.department,
                       profile.person_name as "personName",
                       profile.mac_address as "macAddress",
                       profile.ip_address as "ipAddress",
                       profile.phone,
                       ip.importance_level as "importanceLevel",
                       ip.service_type as "serviceType"
                from info_points ip
                left join info_point_profiles profile on profile.info_point_id = ip.id
                where ip.floor_id = ?
                order by ip.id desc
                """,
            floorId
        );
    }

    @PostMapping("/operation")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> createPoint(@RequestBody Map<String, Object> payload) {
        return toDetailMap(create(toPoint(payload)));
    }

    @Override
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public InfoPoint update(@PathVariable Long id, @Valid @RequestBody InfoPoint entity) {
        InfoPoint existing = infoPointMapper.selectById(id);
        if (existing == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        entity.setId(id);
        normalizePoint(entity, existing.getServiceType());
        validateUpdate(entity, id);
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

    @Override
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    @CacheEvict(value = "dashboard", allEntries = true)
    public Map<String, Object> delete(@PathVariable Long id) {
        if (Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
            select exists(select from planned_port_links where info_point_id=? and status='ACTIVE' and (port_b_id is null or is_passive_panel(port_b_id)))
            """, Boolean.class, id))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "请先在机柜管理变更或移除直连链路或普通配线架链路");
        }
        return super.delete(id);
    }

    @PutMapping("/{id}/position")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> updatePosition(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        InfoPoint existing = infoPointMapper.selectById(id);
        if (existing == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "信息点不存在");
        }
        BigDecimal xPercent = requiredPercent(payload.get("xPercent"), "X 坐标");
        BigDecimal yPercent = requiredPercent(payload.get("yPercent"), "Y 坐标");
        Long floorId = longValue(payload.get("floorId"));
        if (floorId == null || !floorId.equals(existing.getFloorId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "信息点不属于当前楼层");
        }
        Long mapAssetId = longValue(payload.get("mapAssetId"));
        if (mapAssetId != null) {
            validateMapAsset(floorId, mapAssetId);
        }
        persistMapPosition(id, mapAssetId, xPercent, yPercent);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", id);
        result.put("floorId", floorId);
        result.put("mapAssetId", mapAssetId);
        result.put("xPercent", xPercent);
        result.put("yPercent", yPercent);
        return result;
    }

    @GetMapping("/room-summary")
    public Map<String, Object> roomSummary(@RequestParam Long floorId, @RequestParam Long roomId) {
        List<Map<String, Object>> records = roomInfoPoints(floorId, roomId);
        return Map.of(
            "floorId", floorId,
            "roomId", roomId,
            "count", records.size(),
            "names", records.stream().map(item -> String.valueOf(item.get("code"))).toList(),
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
        List<Map<String, Object>> staticNodes = staticLinkRows(id);
        List<Map<String, Object>> verifications = verificationRows(staticNodes);
        Map<String, Object> topology = topology(point, staticNodes, verifications);
        var direct = jdbcTemplate.queryForList("""
            select l.id as "plannedLinkId", d.device_id as "switchName", p.port_name as "switchPort",
                   p.port_id as "switchBusinessPortId", d.rack_id as "switchRackId",
                   d.start_u as "switchStartU", d.u_height as "switchUHeight", ip.code as "infoPointName",
                   pd.device_id as "patchPanelName", pp.port_name as "patchPanelPort", pp.port_id as "patchPanelBusinessPortId",
                   pd.rack_id as "patchPanelRackId", pd.start_u as "patchPanelStartU", pd.u_height as "patchPanelUHeight",
                   route.device_id as "routeDeviceCode", route.start_u as "routeStartU",
                   l.wiring_confirmed_at as "wiringConfirmedAt"
            from planned_port_links l join ports p on p.id=l.port_a_id join devices d on d.id=p.device_id
            join info_points ip on ip.id=l.info_point_id
            left join devices route on route.id=l.route_device_id
            left join ports pp on pp.id=l.port_b_id left join devices pd on pd.id=pp.device_id
            where l.info_point_id=? and l.status='ACTIVE' and (l.port_b_id is null or is_passive_panel_type(pd.device_type))
            """, id);
        if (!direct.isEmpty()) {
            topology = new LinkedHashMap<>(direct.get(0));
            topology.put("hasSwitch", true);
            topology.put("hasInfoPoint", true);
            topology.put("hasTopology", true);
            boolean passive = topology.get("patchPanelName") != null;
            topology.put("hasPatchPanel", passive);
            topology.put("comparisonStatus", passive ? "PASSIVE" : "DIRECT");
            topology.put("relationStatus", topology.get("comparisonStatus"));
        }
        return Map.of(
            "point", point,
            "topology", topology,
            "relations", List.of(),
            "staticNodes", staticNodes,
            "verifications", verifications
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

    private void normalizePoint(InfoPoint point, String existingServiceType) {
        point.setCode(required(point.getCode(), "信息点ID不能为空"));
        if (!INFO_POINT_ID.matcher(point.getCode()).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "信息点ID仅支持英文字母、数字和短横线");
        }
        String hostName = StringUtils.hasText(point.getHostName()) ? point.getHostName() : point.getName();
        point.setName(trim(hostName));
        point.setHostName(point.getName());
        validateAndFillLocation(point);
        // Omit an unspecified category so inserts use the catalog default and updates retain the stored value.
        point.setPointType(StringUtils.hasText(point.getPointType()) ? point.getPointType().trim() : null);
        point.setImportanceLevel(normalizeEnum(point.getImportanceLevel(), ""));
        point.setServiceType(normalizeServiceType(point.getServiceType(), existingServiceType));
        point.setStatus(normalizeEnum(point.getStatus(), "ACTIVE"));
        point.setDepartment(trim(point.getDepartment()));
        point.setPersonName(trim(point.getPersonName()));
        point.setPhone(trim(point.getPhone()));
        point.setIpAddress(trim(point.getIpAddress()));
        point.setMacAddress(trim(point.getMacAddress()));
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
                              mac_address = excluded.mac_address,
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
        fillLocations(List.of(point));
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
            point.setHostName(point.getName());
        });
    }

    private void fillLocations(List<InfoPoint> points) {
        if (points.isEmpty()) {
            return;
        }
        List<Long> ids = points.stream().map(InfoPoint::getId).toList();
        String placeholders = String.join(",", ids.stream().map(id -> "?").toList());
        List<Map<String, Object>> locations = jdbcTemplate.queryForList(
            """
                select ip.id, b.name as "buildingName", f.name as "floorName", f.floor_no as "floorNo",
                       r.name as "roomName", r.code as "roomCode", r.room_type as "roomType"
                from info_points ip
                left join floors f on f.id = ip.floor_id
                left join buildings b on b.id = f.building_id
                left join rooms r on r.id = ip.room_id
                where ip.id in (""" + placeholders + ")",
            ids.toArray()
        );
        Map<Long, Map<String, Object>> byPointId = new java.util.HashMap<>();
        locations.forEach(location -> byPointId.put(number(location.get("id")), location));
        points.forEach(point -> {
            Map<String, Object> location = byPointId.get(point.getId());
            point.setHostName(point.getName());
            if (location == null) {
                return;
            }
            point.setBuildingName(string(location.get("buildingName")));
            point.setFloorName(string(location.get("floorName")));
            point.setFloorNo(integer(location.get("floorNo")));
            point.setRoomName(string(location.get("roomName")));
            point.setRoomCode(string(location.get("roomCode")));
            point.setRoomType(string(location.get("roomType")));
        });
    }

    private List<Map<String, Object>> roomInfoPoints(Long floorId, Long roomId) {
        return jdbcTemplate.queryForList(
            """
                select ip.id,
                       ip.code,
                       ip.name,
                       ip.name as "hostName",
                       ip.location,
                       ip.importance_level as "importanceLevel",
                       ip.service_type as "serviceType",
                       profile.department,
                       profile.person_name as "personName",
                       profile.mac_address as "macAddress",
                       profile.ip_address as "ipAddress",
                       profile.phone,
                       b.name as "buildingName",
                       f.name as "floorName",
                       f.floor_no as "floorNo",
                       r.name as "roomName",
                       r.code as "roomCode",
                       r.room_type as "roomType"
                from info_points ip
                left join info_point_profiles profile on profile.info_point_id = ip.id
                left join floors f on f.id = ip.floor_id
                left join buildings b on b.id = f.building_id
                left join rooms r on r.id = ip.room_id
                where ip.floor_id = ?
                  and ip.room_id = ?
                order by ip.id
                """,
            floorId,
            roomId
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
                       n.ref_id as "refId",
                       n.label,
                       port.port_id as "businessPortId",
                       port.port_name as "portName",
                       device.device_id as "deviceId",
                       device.model as "deviceModel",
                       device.rack_id as "rackId",
                       device.start_u as "startU",
                       device.u_height as "uHeight"
                from static_links sl
                left join static_link_nodes n on n.static_link_id = sl.id
                left join ports port on port.id = n.ref_id
                  and n.node_type in ('SWITCH_PORT', 'PATCH_PANEL_PORT', 'IDF_PATCH_PORT', 'SWITCH_PATCH_PORT')
                left join devices device on device.id = port.device_id
                where sl.id = (
                    select candidate.id from static_links candidate
                    where candidate.info_point_id = ? and candidate.status = 'ACTIVE'
                    order by candidate.id desc limit 1
                )
                order by n.node_order
                """,
            infoPointId
        );
    }

    private List<Map<String, Object>> verificationRows(List<Map<String, Object>> staticNodes) {
        Long switchPortId = refIdOf(staticNodes, "SWITCH_PORT");
        Long panelPortId = firstRefId(
            staticNodes,
            "PATCH_PANEL_PORT",
            "IDF_PATCH_PORT",
            "SWITCH_PATCH_PORT"
        );
        if (switchPortId == null || panelPortId == null) {
            return List.of();
        }
        return jdbcTemplate.queryForList(
            """
                select link.id as "plannedLinkId", verification.state,
                       verification.reason_code as "reasonCode",
                       verification.verification_level as "verificationLevel",
                       verification.panel_status as "panelStatus",
                       verification.panel_jumper_uid as "panelJumperUid",
                       verification.panel_observed_at as "panelObservedAt",
                       sw_port.admin_status as "switchAdminStatus",
                       sw_port.oper_status as "switchOperStatus",
                       sw_port.last_poll_time as "switchObservedAt",
                       verification.verified_at as "verifiedAt"
                from planned_port_links link
                left join nms_switch_ports sw_port on sw_port.device_port_id = link.port_a_id
                left join planned_link_verifications verification on verification.planned_link_id = link.id
                where link.status = 'ACTIVE'
                  and ((link.port_a_id = ? and link.port_b_id = ?)
                    or (link.port_a_id = ? and link.port_b_id = ?))
                order by link.id desc
                """,
            switchPortId,
            panelPortId,
            switchPortId,
            panelPortId
        );
    }

    private Map<String, Object> topology(
        Map<String, Object> point,
        List<Map<String, Object>> staticNodes,
        List<Map<String, Object>> verifications
    ) {
        Map<String, Object> switchNode = rowOf(staticNodes, "SWITCH_PORT");
        Map<String, Object> panelNode = firstRow(staticNodes, "PATCH_PANEL_PORT", "IDF_PATCH_PORT", "SWITCH_PATCH_PORT");
        Map<String, Object> infoNode = rowOf(staticNodes, "INFO_POINT");
        String switchDeviceId = firstText(switchNode.get("deviceId"));
        String panelDeviceId = firstText(panelNode.get("deviceId"));
        String switchName = firstText(switchDeviceId, switchNode.get("label"));
        String patchPanelName = firstText(panelDeviceId, panelNode.get("label"));
        String switchPort = switchDeviceId.isBlank() ? "" : firstText(switchNode.get("portName"), switchNode.get("label"));
        String patchPort = panelDeviceId.isBlank() ? "" : firstText(panelNode.get("portName"), panelNode.get("label"));
        String dtuName = "";
        String infoPointName = staticNodes.isEmpty() ? "" : firstText(infoNode.get("label"), point.get("code"));
        boolean hasSwitch = !switchName.isBlank() || !switchPort.isBlank();
        boolean hasPatchPanel = !patchPanelName.isBlank() || !patchPort.isBlank();
        boolean hasInfoPoint = !infoPointName.isBlank();
        boolean hasDtu = !dtuName.isBlank();
        boolean hasTopology = !staticNodes.isEmpty() && hasSwitch && hasPatchPanel && hasInfoPoint;
        Long switchPortId = refIdOf(staticNodes, "SWITCH_PORT");
        Long panelPortId = firstRefId(staticNodes, "PATCH_PANEL_PORT", "IDF_PATCH_PORT", "SWITCH_PATCH_PORT");
        Map<String, Object> verification = verifications.stream().findFirst().orElse(Map.of());
        String verificationState = firstText(verification.get("state"));
        String comparisonStatus;
        if (!hasTopology) {
            comparisonStatus = staticNodes.isEmpty() ? "NO_STATIC" : "STATIC_INVALID";
        } else if ("CORRECT".equals(verificationState)) {
            comparisonStatus = "MATCHED";
        } else if ("ERROR".equals(verificationState)) {
            comparisonStatus = "MISMATCH";
        } else if ("UNKNOWN".equals(verificationState) || "PENDING".equals(verificationState) || !verification.isEmpty()) {
            comparisonStatus = "UNKNOWN";
        } else {
            comparisonStatus = "NOT_CONNECTED";
        }
        boolean matched = "MATCHED".equals(comparisonStatus);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("switchName", switchName);
        result.put("switchPort", switchPort);
        result.put("patchPanelName", patchPanelName);
        result.put("patchPanelPort", patchPort);
        result.put("infoPointName", infoPointName);
        result.put("dtuName", dtuName);
        result.put("switchBusinessPortId", switchNode.get("businessPortId"));
        result.put("switchRackId", switchNode.get("rackId"));
        result.put("switchStartU", switchNode.get("startU"));
        result.put("switchUHeight", switchNode.get("uHeight"));
        result.put("patchPanelBusinessPortId", panelNode.get("businessPortId"));
        result.put("patchPanelRackId", panelNode.get("rackId"));
        result.put("patchPanelStartU", panelNode.get("startU"));
        result.put("patchPanelUHeight", panelNode.get("uHeight"));
        result.put("dtuCode", "");
        result.put("rs485PanelId", "");
        result.put("rs485BusNo", "");
        result.put("relationStatus", comparisonStatus);
        result.put("comparisonStatus", comparisonStatus);
        result.put("hasSwitch", hasSwitch);
        result.put("hasPatchPanel", hasPatchPanel);
        result.put("hasInfoPoint", hasInfoPoint);
        result.put("hasDtu", hasDtu);
        result.put("dtuToPatchOk", hasDtu && hasPatchPanel);
        result.put("switchToPatchOk", matched);
        result.put("patchToInfoPointOk", matched);
        result.put("hasTopology", hasTopology);
        result.put("verificationState", verificationState);
        result.put("verificationReasonCode", firstText(verification.get("reasonCode")));
        result.put("verificationLevel", firstText(verification.get("verificationLevel")));
        result.put("verificationAt", verification.get("verifiedAt") == null ? "" : verification.get("verifiedAt"));
        if (!staticNodes.isEmpty()) {
            result.put("staticLinkCode", firstText(staticNodes.get(0).get("staticLinkCode")));
            result.put("staticLinkName", firstText(staticNodes.get(0).get("staticLinkName")));
        }
        return result;
    }

    private Long refIdOf(List<Map<String, Object>> rows, String nodeType) {
        return longValue(rowOf(rows, nodeType).get("refId"));
    }

    private Long firstRefId(List<Map<String, Object>> rows, String... nodeTypes) {
        return longValue(firstRow(rows, nodeTypes).get("refId"));
    }

    private Map<String, Object> rowOf(List<Map<String, Object>> rows, String nodeType) {
        return rows.stream()
            .filter(row -> nodeType.equalsIgnoreCase(string(row.get("nodeType"))))
            .findFirst()
            .orElse(Map.of());
    }

    private Map<String, Object> firstRow(List<Map<String, Object>> rows, String... nodeTypes) {
        for (String nodeType : nodeTypes) {
            Map<String, Object> row = rowOf(rows, nodeType);
            if (!row.isEmpty()) {
                return row;
            }
        }
        return Map.of();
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
                       ip.name as "hostName",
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
                       profile.phone,
                       b.name as "buildingName",
                       f.name as "floorName",
                       f.floor_no as "floorNo",
                       r.name as "roomName",
                       r.code as "roomCode",
                       r.room_type as "roomType"
                from info_points ip
                left join info_point_profiles profile on profile.info_point_id = ip.id
                left join floors f on f.id = ip.floor_id
                left join buildings b on b.id = f.building_id
                left join rooms r on r.id = ip.room_id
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
        point.setHostName(string(payload.get("hostName")));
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

    private String normalizeServiceType(String value, String existing) {
        if (!StringUtils.hasText(value)) return existing == null ? "DATA" : existing;
        String requested = value.trim();
        if (requested.equals(existing)) return requested;
        String normalized = requested.toUpperCase(Locale.ROOT);
        if (SERVICE_TYPES.contains(normalized)) return normalized;
        if (!Boolean.TRUE.equals(jdbcTemplate.queryForObject(
            "select exists(select 1 from info_point_types where code = ? and enabled)", Boolean.class, requested))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不支持的信息点类型: " + value);
        }
        return requested;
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

    private Integer integer(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    private BigDecimal decimal(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        return value instanceof BigDecimal decimal ? decimal : new BigDecimal(String.valueOf(value));
    }

    private void validateUpdate(InfoPoint point, Long id) {
        QueryWrapper<InfoPoint> wrapper = new QueryWrapper<InfoPoint>()
            .eq("code", point.getCode())
            .ne("id", id);
        if (infoPointMapper.selectCount(wrapper) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "信息点ID已存在");
        }
        if (macExists(point.getMacAddress(), id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MAC地址已存在");
        }
    }

    private void validateAndFillLocation(InfoPoint point) {
        if (point.getFloorId() == null || point.getRoomId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择信息点所在的楼层和房间");
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                select b.name as "buildingName", f.name as "floorName", f.floor_no as "floorNo",
                       r.name as "roomName", r.code as "roomCode", r.room_type as "roomType"
                from rooms r
                join floors f on f.id = r.floor_id
                left join buildings b on b.id = f.building_id
                where r.id = ? and f.id = ?
                """,
            point.getRoomId(),
            point.getFloorId()
        );
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "所选房间不属于当前楼层");
        }
        Map<String, Object> location = rows.get(0);
        point.setBuildingName(string(location.get("buildingName")));
        point.setFloorName(string(location.get("floorName")));
        point.setFloorNo(integer(location.get("floorNo")));
        point.setRoomName(string(location.get("roomName")));
        point.setRoomCode(string(location.get("roomCode")));
        point.setRoomType(string(location.get("roomType")));
        point.setLocation(locationText(location));
    }

    private String locationText(Map<String, Object> location) {
        return String.join("｜",
            string(location.get("buildingName")),
            string(location.get("floorName")),
            string(location.get("floorNo")),
            string(location.get("roomName")),
            string(location.get("roomCode")),
            string(location.get("roomType"))
        );
    }

    private BigDecimal requiredPercent(Object value, String label) {
        BigDecimal decimal = decimal(value);
        if (decimal == null || decimal.compareTo(BigDecimal.ZERO) < 0 || decimal.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + "必须在 0 到 100 之间");
        }
        return decimal;
    }

    private void validateMapAsset(Long floorId, Long mapAssetId) {
        Long mapCount = jdbcTemplate.queryForObject(
            "select count(*) from map_assets where id = ? and floor_id = ?",
            Long.class,
            mapAssetId,
            floorId
        );
        if (mapCount == null || mapCount == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "所选地图不属于当前楼层");
        }
    }

    private void persistMapPosition(Long id, Long mapAssetId, BigDecimal xPercent, BigDecimal yPercent) {
        int updated = jdbcTemplate.update(
            "update info_points set map_asset_id = ?, x_percent = ?, y_percent = ?, updated_at = now() where id = ?",
            mapAssetId,
            xPercent,
            yPercent,
            id
        );
        if (updated != 1) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "信息点地图坐标保存失败");
        }
    }

    private void assignInitialFloorMapPosition(InfoPoint point) {
        if (point.getId() == null || point.getFloorId() == null || point.getMapAssetId() != null
            || point.getXPercent() != null || point.getYPercent() != null) {
            return;
        }
        int updated = jdbcTemplate.update(
            """
            update info_points ip
            set map_asset_id = latest.id,
                x_percent = 8 + mod(ip.id * 37, 84),
                y_percent = 8 + mod(ip.id * 53, 84),
                updated_at = now()
            from (
                select id from map_assets where floor_id = ? order by id desc limit 1
            ) latest
            where ip.id = ? and ip.map_asset_id is null and ip.x_percent is null and ip.y_percent is null
            """,
            point.getFloorId(), point.getId()
        );
        if (updated > 0) {
            point.setXPercent(BigDecimal.valueOf(8 + Math.floorMod(point.getId() * 37, 84)));
            point.setYPercent(BigDecimal.valueOf(8 + Math.floorMod(point.getId() * 53, 84)));
        }
    }
}
