package com.smartpatch.panel.service;

import com.smartpatch.panel.rack.PortTopologyService;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import com.smartpatch.panel.rack.RackConflictException;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TemplateExcelImportService {

    public static final List<String> STATIC_LINK_HEADERS = List.of(
        "楼栋名称", "楼层名称", "房间名称", "房间类型", "交换机ID", "交换机端口ID", "交换机端口名",
        "楼栋名称", "楼层名称", "房间名称", "房间类型", "配线架ID", "配线架端口",
        "楼栋名称", "楼层名称", "房间名称", "房间类型", "信息点ID"
    );

    private static final List<String> RACK_HEADERS = java.util.stream.Stream.concat(
        STATIC_LINK_HEADERS.stream(),java.util.stream.Stream.of("交换机机柜编号","配线架机柜编号")).toList();

    private static final List<String> PANEL_HEADERS = java.util.stream.Stream.concat(
        RACK_HEADERS.stream(), java.util.stream.Stream.of("配线架类型")).toList();

    public static final List<String> INFO_POINT_HEADERS = List.of(
        "楼栋名称", "楼层名称", "楼层号", "房间名称", "房间号", "房间类型", "信息点ID", "信息点IP", "信息点MAC",
        "信息点主机名称", "部门", "联系人", "电话", "类型", "重要程度"
    );

    private static final Pattern IPV4 = Pattern.compile(
        "^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$"
    );
    private static final Pattern MAC = Pattern.compile("^[0-9A-Fa-f]{2}([:-][0-9A-Fa-f]{2}){5}$");
    private static final Pattern INFO_POINT_ID = Pattern.compile("^[A-Za-z0-9-]+$");

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate rowTransactionTemplate;
    private final PortTopologyService topologyService;
    private final Duration previewTtl;
    private final int previewMaxEntries;
    private final int previewMaxRows;
    private final Object previewLock = new Object();
    private final Map<String, ImportPreview> previews = new LinkedHashMap<>();

    @Autowired
    public TemplateExcelImportService(
        JdbcTemplate jdbcTemplate,
        PlatformTransactionManager transactionManager,
        PortTopologyService topologyService,
        @Value("${app.import.preview-ttl:30m}") Duration previewTtl,
        @Value("${app.import.preview-max-entries:100}") int previewMaxEntries,
        @Value("${app.import.preview-max-rows:50000}") int previewMaxRows
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.topologyService = topologyService;
        this.previewTtl = requirePositive(previewTtl, "导入预览有效期");
        this.previewMaxEntries = requirePositive(previewMaxEntries, "导入预览数量上限");
        this.previewMaxRows = requirePositive(previewMaxRows, "导入预览行数上限");
        this.rowTransactionTemplate = new TransactionTemplate(transactionManager);
        this.rowTransactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    TemplateExcelImportService(JdbcTemplate jdbcTemplate) {
        this(jdbcTemplate, null);
    }

    TemplateExcelImportService(JdbcTemplate jdbcTemplate, PortTopologyService topologyService) {
        this(jdbcTemplate, topologyService, Duration.ofMinutes(30), 100, 50_000);
    }

    TemplateExcelImportService(
        JdbcTemplate jdbcTemplate,
        PortTopologyService topologyService,
        Duration previewTtl,
        int previewMaxEntries,
        int previewMaxRows
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.rowTransactionTemplate = null;
        this.topologyService = topologyService;
        this.previewTtl = previewTtl;
        this.previewMaxEntries = previewMaxEntries;
        this.previewMaxRows = previewMaxRows;
    }

    public Map<String, Object> validateStaticLinks(MultipartFile file) throws IOException {
        List<ExcelRow> excelRows = readRows(file, "静态链路信息", STATIC_LINK_HEADERS);
        List<ImportRow> rows = new ArrayList<>();
        Map<String, Integer> switchKeys = new LinkedHashMap<>();
        Map<String, Integer> panelKeys = new LinkedHashMap<>();
        Map<String, Integer> pointKeys = new LinkedHashMap<>();
        for (ExcelRow excelRow : excelRows) {
            List<String> errors = new ArrayList<>();
            Map<String, String> data = excelRow.data();
            boolean direct = validateStaticFields(data, errors);

            String switchRoomType = data.get("D 房间类型");
            String panelRoomType = data.get("K 房间类型");
            String pointRoomType = data.get("Q 房间类型");
            if (StringUtils.hasText(switchRoomType) && !"配线间".equals(switchRoomType)) {
                errors.add("交换机房间类型必须为配线间");
            }
            if (StringUtils.hasText(panelRoomType) && !"配线间".equals(panelRoomType)) {
                errors.add("配线架房间类型必须为配线间");
            }
            if (StringUtils.hasText(pointRoomType) && !isRoomType(pointRoomType)) {
                errors.add("信息点房间类型必须为普通房间或配线间");
            }
            if (!StringUtils.hasText(data.get("F 交换机端口ID"))) {
                errors.add("交换机端口ID不能为空");
            }
            if (!direct && !StringUtils.hasText(data.get("M 配线架端口"))) {
                errors.add("配线架端口不能为空");
            }

            duplicateInFile(switchKeys, data.get("E 交换机ID") + "|" + data.get("F 交换机端口ID"), excelRow.rowIndex(), "同一交换机端口在文件内重复绑定", errors);
            if (!direct) duplicateInFile(panelKeys, data.get("L 配线架ID") + "|" + data.get("M 配线架端口"), excelRow.rowIndex(), "同一配线架端口在文件内重复绑定", errors);
            duplicateInFile(pointKeys, data.get("N 楼栋名称") + "|" + data.get("O 楼层名称") + "|" + data.get("P 房间名称") + "|" + data.get("R 信息点ID"), excelRow.rowIndex(), "同一信息点在文件内重复绑定", errors);

            Map<String, Object> refs = new LinkedHashMap<>();
            if (errors.isEmpty()) {
                LocationRef switchLocation = resolveLocation(data.get("A 楼栋名称"), data.get("B 楼层名称"), data.get("C 房间名称"), "配线间", "交换机", errors);
                LocationRef panelLocation = direct ? null : resolveLocation(data.get("H 楼栋名称"), data.get("I 楼层名称"), data.get("J 房间名称"), "配线间", "配线架", errors);
                LocationRef pointLocation = resolveLocation(data.get("N 楼栋名称"), data.get("O 楼层名称"), data.get("P 房间名称"), pointRoomType, "信息点", errors);
                DeviceRef switchDevice = switchLocation == null ? null : resolveDevice(switchLocation.roomId(), data.get("E 交换机ID"), data.get("S 交换机机柜编号"), "SWITCH", "交换机", errors);
                DeviceRef panelDevice = panelLocation == null ? null : resolveDevice(panelLocation.roomId(), data.get("L 配线架ID"), data.get("T 配线架机柜编号"), "PATCH_PANEL", "配线架", errors);
                Integer switchBusinessPortId = parsePortId(data.get("F 交换机端口ID"), "交换机端口ID", errors);
                Integer panelBusinessPortId = direct ? null : parsePortId(data.get("M 配线架端口"), "配线架端口ID", errors);
                PortRef switchPort = switchDevice == null || switchBusinessPortId == null
                    ? null
                    : resolvePort(switchDevice.deviceId(), switchBusinessPortId, data.get("G 交换机端口名"), true, "交换机端口", errors);
                PortRef panelPort = panelDevice == null || panelBusinessPortId == null
                    ? null
                    : resolvePort(panelDevice.deviceId(), panelBusinessPortId, null, false, "配线架端口", errors);
                InfoPointRef infoPoint = pointLocation == null ? null : resolveInfoPoint(pointLocation, data.get("R 信息点ID"), errors);
                if (switchDevice != null && panelDevice != null && !switchDevice.rackId().equals(panelDevice.rackId())
                    && (!StringUtils.hasText(data.get("S 交换机机柜编号")) || !StringUtils.hasText(data.get("T 配线架机柜编号")))) {
                    errors.add("跨柜链路必须明确填写交换机机柜编号和配线架机柜编号");
                }
                if (direct && StringUtils.hasText(data.get("T 配线架机柜编号"))) {
                    errors.add("直连不能填写配线架机柜编号");
                }
                refs.put("direct", direct);
                String declared = data.get("U 配线架类型");
                if (direct && StringUtils.hasText(declared)) errors.add("直连不能填写配线架类型");
                if (panelDevice != null) {
                    String type = panelDevice.type();
                    refs.put("panelType", type);
                    if (StringUtils.hasText(declared) && !declared.equals(panelLabel(type))) {
                        errors.add("配线架类型与台账不符，当前为" + panelLabel(type));
                    }
                }
                LocationRef origin = direct ? switchLocation : panelLocation;
                if (origin != null && pointLocation != null && !origin.buildingId().equals(pointLocation.buildingId())) {
                    errors.add("信息点必须属于机柜所在楼栋");
                }
                putRef(refs, "switchDeviceId", switchDevice == null ? null : switchDevice.deviceId());
                putRef(refs, "switchRackId", switchDevice == null ? null : switchDevice.rackId());
                putRef(refs, "switchPortId", switchPort == null ? null : switchPort.portId());
                putRef(refs, "panelDeviceId", panelDevice == null ? null : panelDevice.deviceId());
                putRef(refs, "panelRackId", panelDevice == null ? null : panelDevice.rackId());
                putRef(refs, "panelPortId", panelPort == null ? null : panelPort.portId());
                putRef(refs, "infoPointId", infoPoint == null ? null : infoPoint.infoPointId());
                if (errors.isEmpty() && topologyService != null) {
                    try {
                        topologyService.validatePlannedLink(
                            switchDevice.rackId(),
                            switchPort.portId(),
                            direct ? null : panelPort.portId(),
                            infoPoint.infoPointId()
                        );
                    } catch (ResponseStatusException exception) {
                        errors.add(exception.getReason() == null ? "静态链路不满足规划规则" : exception.getReason());
                    }
                }
            }
            rows.add(new ImportRow(excelRow.rowIndex(), errors.isEmpty(), data, errors, refs));
        }
        return storePreview("static-links", rows);
    }

    private String panelLabel(String type) {
        return switch (type) {
            case "PASSIVE_PATCH_PANEL" -> "普通配线架";
            case "ELECTRONIC_PATCH_PANEL" -> "电子配线架";
            default -> type;
        };
    }

    public byte[] staticLinkTemplate() throws IOException {
        return templateWorkbook("静态链路信息", PANEL_HEADERS);
    }

    public byte[] exportRackPlans() throws IOException {
        var fields = List.of("id","switch_path","switch_code","switch_port","panel_path","panel_code","panel_port",
            "point_code","switch_domain","link_domain","controlling_dtu_id","port_a_id","port_b_id","info_point_id","panel_type");
        var rows = jdbcTemplate.queryForList("select * from rack_link_locations order by id").stream()
            .map(row -> fields.stream().map(key -> "panel_type".equals(key) && row.get(key) != null ? panelLabel(row.get(key).toString()) : exportText(row.get(key))).toList()).toList();
        return workbook("规划链路",List.of("链路ID","交换机机柜","交换机","交换机端口","配线架机柜","配线架","配线架端口",
            "信息点","交换机默认域","链路管理域","实际控制DTU主键","交换机端口主键","配线架端口主键","信息点主键","配线架类型"),rows);
    }

    public byte[] infoPointTemplate() throws IOException {
        return templateWorkbook("信息点", INFO_POINT_HEADERS);
    }

    public byte[] exportInfoPoints() throws IOException {
        List<Map<String, Object>> records = jdbcTemplate.queryForList(
            """
                select b.name as building_name,
                       f.name as floor_name,
                       f.floor_no,
                       r.name as room_name,
                       r.code as room_code,
                       coalesce(r.classification_code, r.room_type) as room_type,
                       ip.code as info_point_code,
                       profile.ip_address,
                       profile.mac_address,
                       ip.name as host_name,
                       profile.department,
                       profile.person_name,
                       profile.phone,
                       ip.service_type,
                       ip.importance_level
                from info_points ip
                left join floors f on f.id = ip.floor_id
                left join buildings b on b.id = f.building_id
                left join rooms r on r.id = ip.room_id
                left join info_point_profiles profile on profile.info_point_id = ip.id
                order by ip.id desc
                """
        );
        List<List<String>> rows = records.stream()
            .map(record -> List.of(
                exportText(record.get("building_name")),
                exportText(record.get("floor_name")),
                exportText(record.get("floor_no")),
                exportText(record.get("room_name")),
                exportText(record.get("room_code")),
                exportRoomType(record.get("room_type")),
                exportText(record.get("info_point_code")),
                exportText(record.get("ip_address")),
                exportText(record.get("mac_address")),
                exportText(record.get("host_name")),
                exportText(record.get("department")),
                exportText(record.get("person_name")),
                exportText(record.get("phone")),
                exportServiceType(record.get("service_type")),
                exportImportance(record.get("importance_level"))
            ))
            .toList();
        return workbook("信息点", INFO_POINT_HEADERS, rows);
    }

    public Map<String, Object> validateInfoPoints(MultipartFile file) throws IOException {
        List<ExcelRow> excelRows = readRows(file, "信息点", INFO_POINT_HEADERS);
        List<ImportRow> rows = new ArrayList<>();
        Map<String, Integer> keys = new LinkedHashMap<>();
        for (ExcelRow excelRow : excelRows) {
            List<String> errors = new ArrayList<>();
            Map<String, String> data = excelRow.data();
            require(data, "A 楼栋名称", "楼栋名称不能为空", errors);
            require(data, "B 楼层名称", "楼层名称不能为空", errors);
            require(data, "C 楼层号", "楼层号不能为空", errors);
            require(data, "D 房间名称", "房间名称不能为空", errors);
            require(data, "E 房间号", "房间号不能为空", errors);
            require(data, "F 房间类型", "房间类型不能为空", errors);
            require(data, "G 信息点ID", "信息点ID不能为空", errors);
            String infoPointId = data.get("G 信息点ID");
            if (StringUtils.hasText(infoPointId) && !INFO_POINT_ID.matcher(infoPointId).matches()) {
                errors.add("信息点ID仅支持英文字母、数字和短横线");
            }
            Integer floorNo = parseFloorNo(data.get("C 楼层号"), errors);
            String roomType = data.get("F 房间类型");
            if (StringUtils.hasText(roomType) && !isRoomType(roomType)) {
                errors.add("房间类型须填写现有基础类别或细分分类编码");
            }
            String serviceType = data.get("N 类型");
            String resolvedType = normalizeServiceType(serviceType);
            if (StringUtils.hasText(serviceType) && resolvedType == null) {
                errors.add("信息点类型不存在，请填写基础资料中的分类编码");
            } else if (resolvedType != null && Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                select exists(select 1 from info_point_types where code = ? and not enabled)
                    and not exists(select 1 from info_points where code = ? and service_type = ?)
                """, Boolean.class, resolvedType, infoPointId, resolvedType))) {
                errors.add("信息点类型已停用，不能新增或更换为该类型");
            }
            String importance = data.get("O 重要程度");
            if (StringUtils.hasText(importance) && normalizeImportance(importance) == null) {
                errors.add("重要程度必须为普通、重要、Common 或 Important");
            }
            String ip = data.get("H 信息点IP");
            if (StringUtils.hasText(ip) && !IPV4.matcher(ip).matches()) {
                errors.add("信息点IP格式不正确");
            }
            String mac = data.get("I 信息点MAC");
            if (StringUtils.hasText(mac) && !MAC.matcher(mac).matches()) {
                errors.add("信息点MAC格式不正确");
            }
            duplicateInFile(keys, infoPointId, excelRow.rowIndex(), "信息点ID在文件内重复", errors);
            Map<String, Object> refs = new LinkedHashMap<>();
            if (errors.isEmpty()) {
                LocationRef location = resolveInfoPointLocation(
                    data.get("A 楼栋名称"), data.get("B 楼层名称"), floorNo,
                    data.get("D 房间名称"), data.get("E 房间号"), roomType, errors
                );
                putRef(refs, "floorId", location == null ? null : location.floorId());
                putRef(refs, "roomId", location == null ? null : location.roomId());
            }
            rows.add(new ImportRow(excelRow.rowIndex(), errors.isEmpty(), data, errors, refs));
        }
        return storePreview("info-points", rows);
    }

    public Map<String, Object> commitStaticLinks(Map<String, Object> payload) {
        ImportPreview preview = claimPreview(payload, "static-links");
        boolean onlyValid = Boolean.parseBoolean(String.valueOf(payload.getOrDefault("onlyValid", "true")));
        int imported = 0;
        int failed = 0;
        List<Map<String, Object>> failures = new ArrayList<>();
        for (ImportRow row : preview.rows()) {
            if (!row.valid()) {
                if (!onlyValid) {
                    failed++;
                    failures.add(row.toMap());
                }
                continue;
            }
            try {
                runInRowTransaction(() -> importStaticLink(row));
                imported++;
            } catch (RuntimeException ex) {
                failed++;
                failures.add(row.withError(ex instanceof ResponseStatusException status ? status.getReason() : "提交失败，请核对端口占用及模板数据").toMap());
            }
        }
        return commitResponse(preview.rows().size(), imported, failed, failures);
    }

    public Map<String, Object> commitInfoPoints(Map<String, Object> payload) {
        ImportPreview preview = claimPreview(payload, "info-points");
        boolean onlyValid = Boolean.parseBoolean(String.valueOf(payload.getOrDefault("onlyValid", "true")));
        String duplicateStrategy = normalizeDuplicateStrategy(payload.get("duplicateStrategy"));
        int imported = 0;
        int failed = 0;
        List<Map<String, Object>> failures = new ArrayList<>();
        for (ImportRow row : preview.rows()) {
            if (!row.valid()) {
                if (!onlyValid) {
                    failed++;
                    failures.add(row.toMap());
                }
                continue;
            }
            try {
                runInRowTransaction(() -> importInfoPoint(row, duplicateStrategy));
                imported++;
            } catch (RuntimeException ex) {
                failed++;
                failures.add(row.withError(ex.getMessage()).toMap());
            }
        }
        return commitResponse(preview.rows().size(), imported, failed, failures);
    }

    private void runInRowTransaction(Runnable action) {
        if (rowTransactionTemplate == null) {
            action.run();
            return;
        }
        rowTransactionTemplate.executeWithoutResult(status -> action.run());
    }

    private void importInfoPoint(ImportRow row, String duplicateStrategy) {
        Map<String, String> data = row.data();
        Long floorId = number(row.refs().get("floorId"));
        Long roomId = number(row.refs().get("roomId"));
        String code = data.get("G 信息点ID");
        String location = String.join("｜", data.get("A 楼栋名称"), data.get("B 楼层名称"), data.get("C 楼层号"), data.get("D 房间名称"), data.get("E 房间号"));
        String name = StringUtils.hasText(data.get("J 信息点主机名称")) ? data.get("J 信息点主机名称").trim() : "";
        List<Long> existing = jdbcTemplate.queryForList(
            "select id from info_points where floor_id = ? and room_id = ? and code = ? order by id limit 1",
            Long.class,
            floorId,
            roomId,
            code
        );
        if (existing.isEmpty()) {
            existing = jdbcTemplate.queryForList("select id from info_points where code = ? order by id limit 1", Long.class, code);
        }
        Long infoPointId;
        if (!existing.isEmpty()) {
            if ("skip".equals(duplicateStrategy)) {
                return;
            }
            if ("error".equals(duplicateStrategy)) {
                throw new IllegalArgumentException("信息点已存在: " + code);
            }
            infoPointId = existing.get(0);
            jdbcTemplate.update(
                """
                    update info_points
                    set floor_id = ?, room_id = ?, code = ?, name = ?, location = ?,
                        point_type = case when service_type = ? then point_type else ? end, importance_level = ?, service_type = ?, status = 'ACTIVE', updated_at = now()
                    where id = ?
                    """,
                floorId,
                roomId,
                code,
                name,
                location,
                normalizeServiceTypeOrDefault(data.get("N 类型")),
                normalizeServiceTypeOrDefault(data.get("N 类型")),
                normalizeImportanceOrDefault(data.get("O 重要程度")),
                normalizeServiceTypeOrDefault(data.get("N 类型")),
                infoPointId
            );
        } else {
            infoPointId = jdbcTemplate.queryForObject(
                """
                    insert into info_points(floor_id, room_id, code, name, location, point_type, importance_level, service_type, status)
                    values (?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE')
                    returning id
                    """,
                Long.class,
                floorId,
                roomId,
                code,
                name,
                location,
                normalizeServiceTypeOrDefault(data.get("N 类型")),
                normalizeImportanceOrDefault(data.get("O 重要程度")),
                normalizeServiceTypeOrDefault(data.get("N 类型"))
            );
        }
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
            infoPointId,
            data.get("L 联系人"),
            data.get("M 电话"),
            data.get("K 部门"),
            data.get("H 信息点IP"),
            data.get("I 信息点MAC"),
            buildSearchText(code, name, location, data.get("H 信息点IP"), data.get("I 信息点MAC"), data.get("K 部门"), data.get("L 联系人"), data.get("M 电话"))
        );
    }

    private void importStaticLink(ImportRow row) {
        Map<String, String> data = row.data();
        Long rackId = number(row.refs().get("switchRackId"));
        Long switchPortId = number(row.refs().get("switchPortId"));
        Long panelPortId = number(row.refs().get("panelPortId"));
        Long infoPointId = number(row.refs().get("infoPointId"));
        var locked=jdbcTemplate.queryForList("""
            select p.id,d.rack_id,r.code,d.device_type from ports p join devices d on d.id=p.device_id join racks r on r.id=d.rack_id
            where p.id in (?,?) order by p.id for update of p,d
            """,switchPortId,panelPortId);
        if (locked.size() != (panelPortId == null ? 1 : 2)) {
            throw new RackConflictException("预检后端口已移除或设备已卸载，请重新导入");
        }
        for (var endpoint : locked) {
            boolean sw=switchPortId.equals(endpoint.get("id"));
            if (!sw && !row.refs().get("panelType").equals(endpoint.get("device_type"))) {
                throw new RackConflictException("预检后配线架类型已变化，请重新导入");
            }
            String expected=data.get(sw ? "S 交换机机柜编号" : "T 配线架机柜编号");
            Long expectedRack = sw ? rackId : number(row.refs().get("panelRackId"));
            if (!java.util.Objects.equals(expectedRack, endpoint.get("rack_id"))
                || (StringUtils.hasText(expected) && !expected.equals(endpoint.get("code"))))
                throw new RackConflictException("预检后机柜或设备位置已变化，请重新导入");
        }
        String middle = panelPortId == null ? "DIRECT"
            : sanitize(data.get("L 配线架ID")) + "-" + sanitize(data.get("M 配线架端口"));
        String linkCode = "SL-" + sanitize(data.get("E 交换机ID")) + "-" + sanitize(data.get("F 交换机端口ID"))
            + "-" + middle + "-" + infoPointId;
        // Retain retired baselines. Segment codes also need space for the "-PANEL-SWITCH" suffix.
        if (linkCode.length() > 115 || Boolean.TRUE.equals(jdbcTemplate.queryForObject(
            "select exists(select from static_links where link_code=? and status='INACTIVE')", Boolean.class, linkCode))) {
            linkCode = linkCode.substring(0, Math.min(78, linkCode.length())) + "-" + UUID.randomUUID();
        }
        String pointLabel = String.join("｜", data.get("N 楼栋名称"), data.get("O 楼层名称"), data.get("P 房间名称"), data.get("R 信息点ID"));
        String panelLabel = String.join("｜", data.get("H 楼栋名称"), data.get("I 楼层名称"), data.get("J 房间名称"), data.get("L 配线架ID"), "端口ID " + data.get("M 配线架端口"));
        String switchLabel = String.join("｜", data.get("A 楼栋名称"), data.get("B 楼层名称"), data.get("C 房间名称"), data.get("E 交换机ID"), "端口ID " + data.get("F 交换机端口ID"), data.get("G 交换机端口名"));
        Long linkId = jdbcTemplate.queryForObject(
            """
                insert into static_links(link_code, name, info_point_id, start_label, end_label, status)
                values (?, ?, ?, ?, ?, 'ACTIVE')
                returning id
                """,
            Long.class,
            linkCode,
            data.get("R 信息点ID") + " 静态链路",
            infoPointId,
            pointLabel,
            switchLabel
        );
        Long infoNodeId = createStaticNode(linkId, 1, "INFO_POINT", infoPointId, pointLabel);
        if (Boolean.TRUE.equals(row.refs().get("direct"))) {
            Long switchNodeId = createStaticNode(linkId, 2, "SWITCH_PORT", switchPortId, switchLabel);
            createStaticSegment(linkId, infoNodeId, switchNodeId, linkCode + "-POINT-SWITCH");
        } else {
            Long panelNodeId = createStaticNode(linkId, 2, "PATCH_PANEL_PORT", panelPortId, panelLabel);
            Long switchNodeId = createStaticNode(linkId, 3, "SWITCH_PORT", switchPortId, switchLabel);
            createStaticSegment(linkId, infoNodeId, panelNodeId, linkCode + "-POINT-PANEL");
            createStaticSegment(linkId, panelNodeId, switchNodeId, linkCode + "-PANEL-SWITCH");
        }
        if (topologyService == null) {
            throw new IllegalStateException("规划链路服务不可用");
        }
        topologyService.createStaticPlannedLink(
            rackId,
            switchPortId,
            panelPortId,
            infoPointId,
            linkId,
            data.get("R 信息点ID") + " 配线链路"
        );
    }

    private List<ExcelRow> readRows(MultipartFile file, String sheetName, List<String> headers) throws IOException {
        String filename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!filename.endsWith(".xlsx") && !filename.endsWith(".xls")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "只允许上传 xlsx 或 xls 文件");
        }
        DataFormatter formatter = new DataFormatter(Locale.CHINA, false);
        try (var workbook = WorkbookFactory.create(file.getInputStream())) {
            Sheet sheet = workbook.getSheet(sheetName);
            if (sheet == null) {
                for (int i = 0; i < workbook.getNumberOfSheets(); i++) {
                    Sheet candidate = workbook.getSheetAt(i);
                    if (candidate.getSheetName().contains(sheetName)) {
                        sheet = candidate;
                        break;
                    }
                }
            }
            if (sheet == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Excel 缺少 Sheet：" + sheetName);
            }
            if (headers.equals(STATIC_LINK_HEADERS) && sheet.getRow(0)!=null
                && "交换机机柜编号".equals(text(sheet.getRow(0).getCell(18),formatter))) {
                headers = "配线架类型".equals(text(sheet.getRow(0).getCell(20), formatter)) ? PANEL_HEADERS : RACK_HEADERS;
            }
            validateHeaders(sheet.getRow(0), formatter, headers);
            List<ExcelRow> rows = new ArrayList<>();
            for (int rowIndex = 1; rowIndex <= sheet.getLastRowNum(); rowIndex++) {
                Row row = sheet.getRow(rowIndex);
                if (row == null) {
                    continue;
                }
                Map<String, String> values = new LinkedHashMap<>();
                boolean hasText = false;
                for (int column = 0; column < headers.size(); column++) {
                    String value = text(row.getCell(column), formatter);
                    hasText = hasText || StringUtils.hasText(value);
                    String key = columnLabel(column) + " " + headers.get(column);
                    values.put(key, value);
                    values.putIfAbsent(headers.get(column), value);
                }
                if (hasText) {
                    rows.add(new ExcelRow(rowIndex + 1, values));
                }
            }
            return rows;
        }
    }

    private byte[] templateWorkbook(String sheetName, List<String> headers) throws IOException {
        return workbook(sheetName, headers, List.of());
    }

    private byte[] workbook(String sheetName, List<String> headers, List<List<String>> rows) throws IOException {
        try (Workbook workbook = new XSSFWorkbook(); var output = new java.io.ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet(sheetName);
            Row headerRow = sheet.createRow(0);
            for (int index = 0; index < headers.size(); index++) {
                headerRow.createCell(index).setCellValue(headers.get(index));
                sheet.setColumnWidth(index, 18 * 256);
            }
            for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
                Row row = sheet.createRow(rowIndex + 1);
                List<String> values = rows.get(rowIndex);
                for (int column = 0; column < headers.size(); column++) {
                    row.createCell(column).setCellValue(column < values.size() ? values.get(column) : "");
                }
            }
            if (headers.equals(PANEL_HEADERS)) {
                sheet.createFreezePane(0, 1);
                var helper = sheet.getDataValidationHelper();
                var choices = helper.createExplicitListConstraint(new String[]{"普通配线架", "电子配线架"});
                var range = new org.apache.poi.ss.util.CellRangeAddressList(1, 1048575, 20, 20);
                var validation = helper.createValidation(choices, range);
                validation.setEmptyCellAllowed(true);
                validation.setShowErrorBox(true);
                sheet.addValidationData(validation);
                var guide = workbook.createSheet("填写说明");
                guide.setColumnWidth(0, 110 * 256);
                var notes = List.of("仅在“静态链路信息”表填写，每行一条规划。设备、端口和信息点须已建档并可用。",
                    "直连信息点：H–M、T、U 留空。经配线架：填全 A–R，M 填配线架端口 ID。",
                    "跨柜须填 S、T 机柜编号。U 可选，留空按设备台账识别，填写时须与台账一致。",
                    "普通配线架：普通跳线和固定布线，导入后到机柜核对并人工确认，无 RFID 核验。",
                    "电子配线架：按设备的 RFID 观测核验。导入不会代替现场确认。");
                for (int i = 0; i < notes.size(); i++) guide.createRow(i).createCell(0).setCellValue(notes.get(i));
            }
            workbook.write(output);
            return output.toByteArray();
        }
    }

    private String exportText(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private String exportRoomType(Object value) {
        String text = exportText(value).trim();
        if (text.isEmpty()) {
            return "";
        }
        return switch (text.toUpperCase(Locale.ROOT)) {
            case "NORMAL", "普通房间" -> "普通房间";
            case "WIRING", "配线间" -> "配线间";
            default -> text;
        };
    }

    private String exportServiceType(Object value) {
        String text = exportText(value).trim();
        if (text.isEmpty()) {
            return "";
        }
        return switch (text.toUpperCase(Locale.ROOT)) {
            case "DATA" -> "Data";
            case "VOICE" -> "Voice";
            case "ACCESS_CONTROL" -> "AccessControl";
            case "SURVEILLANCE" -> "Surveillance";
            case "AP" -> "AP";
            case "PRINTER" -> "Printer";
            case "OTHER" -> "Other";
            default -> text;
        };
    }

    private String exportImportance(Object value) {
        String text = exportText(value).trim();
        if (text.isEmpty()) {
            return "";
        }
        return switch (text.toUpperCase(Locale.ROOT)) {
            case "NORMAL" -> "Common";
            case "IMPORTANT" -> "Important";
            default -> throw new IllegalStateException("不支持的信息点重要程度: " + text);
        };
    }

    private void validateHeaders(Row headerRow, DataFormatter formatter, List<String> expected) {
        if (headerRow == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Excel 表头不能为空");
        }
        List<String> actual = new ArrayList<>();
        for (int i = 0; i < expected.size(); i++) {
            actual.add(text(headerRow.getCell(i), formatter));
        }
        if (!actual.equals(expected)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Excel 表头必须严格匹配模板字段：" + String.join("，", expected));
        }
        for (int index = expected.size(); index < headerRow.getLastCellNum(); index++) {
            if (StringUtils.hasText(text(headerRow.getCell(index), formatter))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Excel 只能包含模板定义的 " + expected.size() + " 个字段");
            }
        }
    }

    private String text(Cell cell, DataFormatter formatter) {
        return cell == null ? "" : formatter.formatCellValue(cell).trim();
    }

    private boolean validateStaticFields(Map<String, String> data, List<String> errors) {
        boolean direct = java.util.stream.IntStream.range(7, 13)
            .noneMatch(i -> StringUtils.hasText(data.get(columnLabel(i) + " " + STATIC_LINK_HEADERS.get(i))));
        for (int i = 0; i < STATIC_LINK_HEADERS.size(); i++) {
            if (direct && i >= 7 && i < 13) continue;
            String header = STATIC_LINK_HEADERS.get(i);
            require(data, columnLabel(i) + " " + header, header + "不能为空", errors);
        }
        return direct;
    }

    private void require(Map<String, String> data, String key, String message, List<String> errors) {
        if (!StringUtils.hasText(data.get(key))) {
            errors.add(message);
        }
    }

    private LocationRef resolveLocation(String buildingName, String floorName, String roomName, String expectedRoomType, String role, List<String> errors) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                select b.id as building_id, f.id as floor_id, r.id as room_id, r.room_type, r.classification_code, r.normal_room, r.wiring_room
                from buildings b
                join floors f on f.building_id = b.id
                join rooms r on r.floor_id = f.id
                where b.name = ? and f.name = ? and r.name = ?
                order by r.id
                """,
            buildingName,
            floorName,
            roomName
        );
        if (rows.size() != 1) {
            errors.add(role + "位置不存在或不唯一：" + String.join("｜", buildingName, floorName, roomName));
            return null;
        }
        Map<String, Object> row = rows.get(0);
        if ("配线间".equals(expectedRoomType) && !roomSupports(row, true)) {
            errors.add(role + "所在房间必须是配线间：" + roomName);
        }
        if ("普通房间".equals(expectedRoomType) && !roomSupports(row, false)) {
            errors.add(role + "所在房间必须是普通房间：" + roomName);
        }
        return new LocationRef(number(row.get("building_id")), number(row.get("floor_id")), number(row.get("room_id")));
    }

    private LocationRef resolveInfoPointLocation(
        String buildingName,
        String floorName,
        Integer floorNo,
        String roomName,
        String roomCode,
        String expectedRoomType,
        List<String> errors
    ) {
        if (floorNo == null) {
            return null;
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                select b.id as building_id, f.id as floor_id, r.id as room_id, r.room_type, r.classification_code, r.normal_room, r.wiring_room
                from buildings b
                join floors f on f.building_id = b.id
                join rooms r on r.floor_id = f.id
                where b.name = ? and f.name = ? and f.floor_no = ? and r.name = ? and r.code = ?
                order by r.id
                """,
            buildingName,
            floorName,
            floorNo,
            roomName,
            roomCode
        );
        if (rows.size() != 1) {
            errors.add("信息点位置不存在或不唯一：" + String.join("｜", buildingName, floorName, floorNo + "F", roomName, roomCode));
            return null;
        }
        Map<String, Object> row = rows.get(0);
        if ("配线间".equals(expectedRoomType) && !roomSupports(row, true)) {
            errors.add("信息点所在房间必须是配线间：" + roomName);
        }
        if ("普通房间".equals(expectedRoomType) && !roomSupports(row, false)) {
            errors.add("信息点所在房间必须是普通房间：" + roomName);
        }
        if (StringUtils.hasText(expectedRoomType) && !"普通房间".equals(expectedRoomType) && !"配线间".equals(expectedRoomType)
            && !expectedRoomType.equals(row.get("classification_code"))) {
            errors.add("信息点所在房间分类不匹配：" + roomName);
        }
        return new LocationRef(number(row.get("building_id")), number(row.get("floor_id")), number(row.get("room_id")));
    }

    private Integer parseFloorNo(String value, List<String> errors) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (normalized.endsWith("F")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        try {
            int floorNo = Integer.parseInt(normalized);
            if (floorNo == 0) {
                throw new NumberFormatException();
            }
            return floorNo;
        } catch (NumberFormatException ex) {
            errors.add("楼层号必须为 1F、2F、-1F 等格式");
            return null;
        }
    }

    private DeviceRef resolveDevice(Long roomId, String deviceIdentifier, String rackCode, String expectedType, String role, List<String> errors) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                select d.id as device_id, d.rack_id, d.device_type, d.status, d.profile_status, r.status as rack_status
                from devices d
                join racks r on r.id = d.rack_id
                where r.room_id = ?
                  and d.device_id = ? and (?::text is null or r.code=?)
                order by d.id
                """,
            roomId,
            deviceIdentifier, StringUtils.hasText(rackCode) ? rackCode : null, rackCode
        );
        if (rows.size() != 1) {
            errors.add(role + "ID不存在、机柜编号不匹配或不唯一：" + deviceIdentifier);
            return null;
        }
        Map<String, Object> row = rows.get(0);
        if (!deviceTypeMatches(String.valueOf(row.get("device_type")), expectedType)) {
            errors.add(role + "类型不匹配：" + deviceIdentifier);
        }
        if (!"ACTIVE".equalsIgnoreCase(String.valueOf(row.get("status")))) {
            errors.add(role + "未启用：" + deviceIdentifier);
        }
        if (!"READY".equalsIgnoreCase(String.valueOf(row.get("profile_status")))) {
            errors.add(role + "资料未完善：" + deviceIdentifier);
        }
        if (!"ACTIVE".equalsIgnoreCase(String.valueOf(row.get("rack_status")))) {
            errors.add(role + "所在机柜未启用：" + deviceIdentifier);
        }
        return new DeviceRef(number(row.get("device_id")), number(row.get("rack_id")), String.valueOf(row.get("device_type")));
    }

    private PortRef resolvePort(
        Long deviceId,
        Integer businessPortId,
        String portName,
        boolean verifyPortName,
        String role,
        List<String> errors
    ) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            """
                select id, port_id, port_name, port_type, port_purpose, status
                from ports
                where device_id = ?
                  and port_id = ?
                order by id
                """,
            deviceId,
            businessPortId
        );
        if (rows.size() != 1) {
            errors.add(role + "ID不存在、机柜编号不匹配或不唯一：" + businessPortId);
            return null;
        }
        String actualPortName = String.valueOf(rows.get(0).get("port_name"));
        if (verifyPortName && !actualPortName.equals(portName == null ? "" : portName.trim())) {
            errors.add(role + "ID与端口名不一致：" + businessPortId + " 应为 " + actualPortName);
            return null;
        }
        String portType = exportText(rows.get(0).get("port_type")).trim();
        if (!"RJ45".equals(portType) || !"BUSINESS".equals(rows.get(0).get("port_purpose"))) {
            errors.add(role + "只支持 RJ45 端口：" + businessPortId);
            return null;
        }
        String status = exportText(rows.get(0).get("status")).trim();
        if ("INACTIVE".equalsIgnoreCase(status) || "DISABLED".equalsIgnoreCase(status)) {
            errors.add(role + "未启用：" + businessPortId);
            return null;
        }
        return new PortRef(number(rows.get(0).get("id")), businessPortId, actualPortName);
    }

    private Integer parsePortId(String value, String label, List<String> errors) {
        try {
            int portId = Integer.parseInt(value == null ? "" : value.trim());
            if (portId <= 0) {
                throw new NumberFormatException();
            }
            return portId;
        } catch (NumberFormatException exception) {
            errors.add(label + "必须是大于0的端口号");
            return null;
        }
    }

    private InfoPointRef resolveInfoPoint(LocationRef location, String code, List<String> errors) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            "select id, status from info_points where floor_id = ? and room_id = ? and code = ? order by id limit 1",
            location.floorId(),
            location.roomId(),
            code
        );
        if (rows.isEmpty()) {
            errors.add("信息点不存在，请先导入信息点：" + code);
            return null;
        }
        if (!"ACTIVE".equalsIgnoreCase(String.valueOf(rows.get(0).get("status")))) {
            errors.add("信息点未启用：" + code);
            return null;
        }
        return new InfoPointRef(number(rows.get(0).get("id")));
    }

    private Long createStaticNode(Long linkId, int order, String type, Long refId, String label) {
        return jdbcTemplate.queryForObject(
            "insert into static_link_nodes(static_link_id, node_order, node_type, ref_id, label) values (?, ?, ?, ?, ?) returning id",
            Long.class,
            linkId,
            order,
            type,
            refId,
            label
        );
    }

    private void createStaticSegment(Long linkId, Long fromNodeId, Long toNodeId, String cableCode) {
        jdbcTemplate.update(
            "insert into static_link_segments(static_link_id, from_node_id, to_node_id, cable_code, medium, status) values (?, ?, ?, ?, 'copper', 'ACTIVE')",
            linkId,
            fromNodeId,
            toNodeId,
            cableCode
        );
    }

    private Map<String, Object> storePreview(String module, List<ImportRow> rows) {
        String importId = UUID.randomUUID().toString();
        Instant createdAt = Instant.now();
        ImportPreview preview = new ImportPreview(importId, module, List.copyOf(rows), createdAt, createdAt.plus(previewTtl));
        synchronized (previewLock) {
            removeExpiredPreviews(createdAt);
            int retainedRows = previews.values().stream().mapToInt(item -> item.rows().size()).sum();
            if (previews.size() >= previewMaxEntries || retainedRows + rows.size() > previewMaxRows) {
                throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "导入预览容量已满，请提交已有预览、等待其过期，或由管理员调整预览容量"
                );
            }
            previews.put(importId, preview);
        }
        return preview.toMap();
    }

    private ImportPreview claimPreview(Map<String, Object> payload, String module) {
        String importId = String.valueOf(payload.getOrDefault("importId", ""));
        synchronized (previewLock) {
            removeExpiredPreviews(Instant.now());
            ImportPreview preview = previews.get(importId);
            if (preview == null || !module.equals(preview.module())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "导入预校验结果不存在、已过期、正在提交或Backend已重启，请重新上传校验；已提交数据不会撤销");
            }
            previews.remove(importId);
            return preview;
        }
    }

    @Scheduled(fixedDelayString = "${app.import.preview-cleanup-delay-ms:60000}")
    public void cleanupExpiredPreviews() {
        synchronized (previewLock) {
            removeExpiredPreviews(Instant.now());
        }
    }

    private void removeExpiredPreviews(Instant now) {
        previews.values().removeIf(preview -> !preview.expiresAt().isAfter(now));
    }

    private static int requirePositive(int value, String label) {
        if (value <= 0) {
            throw new IllegalArgumentException(label + "必须大于0");
        }
        return value;
    }

    private static Duration requirePositive(Duration value, String label) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(label + "必须大于0");
        }
        return value;
    }

    private Map<String, Object> commitResponse(int total, int imported, int failed, List<Map<String, Object>> failures) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", failed == 0);
        response.put("total", total);
        response.put("imported", imported);
        response.put("failed", failed);
        response.put("failures", failures);
        return response;
    }

    private String normalizeDuplicateStrategy(Object value) {
        String strategy = value == null ? "overwrite" : String.valueOf(value).trim().toLowerCase(Locale.ROOT);
        if (List.of("overwrite", "skip", "error").contains(strategy)) {
            return strategy;
        }
        return "overwrite";
    }

    private boolean isRoomType(String value) {
        return "普通房间".equals(value) || "配线间".equals(value)
            || !jdbcTemplate.queryForList("select code from room_types where code = ?", value).isEmpty();
    }

    private String normalizeServiceType(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "DATA", "数据" -> "DATA";
            case "VOICE", "语音" -> "VOICE";
            case "ACCESS_CONTROL", "ACCESSCONTROL", "门禁" -> "ACCESS_CONTROL";
            case "SURVEILLANCE", "监控" -> "SURVEILLANCE";
            case "AP" -> "AP";
            case "PRINTER", "打印机" -> "PRINTER";
            case "OTHER", "其他" -> "OTHER";
            default -> jdbcTemplate.queryForList("select code from info_point_types where code = ?",
                String.class, value.trim()).stream().findFirst().orElse(null);
        };
    }

    private String normalizeServiceTypeOrDefault(String value) {
        String result = normalizeServiceType(value);
        return result == null ? "DATA" : result;
    }

    private String normalizeImportance(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "普通", "COMMON" -> "NORMAL";
            case "重要", "IMPORTANT" -> "IMPORTANT";
            default -> null;
        };
    }

    private String normalizeImportanceOrDefault(String value) {
        String result = normalizeImportance(value);
        return result == null ? "" : result;
    }

    private boolean roomSupports(Map<String, Object> row, boolean wiring) {
        Object explicit = row.get(wiring ? "wiring_room" : "normal_room");
        if (explicit instanceof Boolean bool) {
            return bool;
        }
        String type = String.valueOf(row.getOrDefault("room_type", "")).toUpperCase(Locale.ROOT);
        if (wiring) {
            return type.contains("WIRING") || type.contains("MDF") || type.contains("IDF") || type.contains("配线") || type.contains("弱电");
        }
        return type.contains("NORMAL") || type.contains("普通") || type.contains("办公室");
    }

    private boolean deviceTypeMatches(String value, String expectedType) {
        String type = value == null ? "" : value.toUpperCase(Locale.ROOT);
        if ("SWITCH".equals(expectedType)) {
            return type.contains("SWITCH") || type.contains("交换机");
        }
        return type.contains("PATCH") || type.contains("PANEL") || type.contains("配线");
    }

    private void duplicateInFile(Map<String, Integer> seen, String key, int rowIndex, String message, List<String> errors) {
        if (!StringUtils.hasText(key.replace("|", ""))) {
            return;
        }
        Integer first = seen.putIfAbsent(key, rowIndex);
        if (first != null) {
            errors.add(message + "，首次出现在第 " + first + " 行");
        }
    }

    private void putRef(Map<String, Object> refs, String key, Object value) {
        if (value != null) {
            refs.put(key, value);
        }
    }

    private Long number(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        return value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
    }

    private String columnLabel(int index) {
        return String.valueOf((char) ('A' + index));
    }

    private String sanitize(String value) {
        return (StringUtils.hasText(value) ? value : "NA").replaceAll("[^A-Za-z0-9_-]", "-");
    }

    private String buildSearchText(String... values) {
        return Arrays.stream(values)
            .filter(StringUtils::hasText)
            .reduce((left, right) -> left + " " + right)
            .orElse("");
    }

    private record ExcelRow(int rowIndex, Map<String, String> data) {
    }

    private record LocationRef(Long buildingId, Long floorId, Long roomId) {
    }

    private record DeviceRef(Long deviceId, Long rackId, String type) {
    }

    private record PortRef(Long portId, Integer businessPortId, String name) {
    }

    private record InfoPointRef(Long infoPointId) {
    }

    private record ImportPreview(
        String importId,
        String module,
        List<ImportRow> rows,
        Instant createdAt,
        Instant expiresAt
    ) {
        Map<String, Object> toMap() {
            int valid = (int) rows.stream().filter(ImportRow::valid).count();
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("importId", importId);
            result.put("total", rows.size());
            result.put("validCount", valid);
            result.put("invalidCount", rows.size() - valid);
            result.put("createdAt", createdAt.toString());
            result.put("expiresAt", expiresAt.toString());
            result.put("rows", rows.stream().map(ImportRow::toMap).toList());
            return result;
        }
    }

    private record ImportRow(int rowIndex, boolean valid, Map<String, String> data, List<String> errors, Map<String, Object> refs) {
        Map<String, Object> toMap() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("rowIndex", rowIndex);
            if (refs.containsKey("panelType")) result.put("panelType", refs.get("panelType"));
            if (refs.containsKey("direct")) result.put("direct", refs.get("direct"));
            result.put("valid", valid);
            result.put("data", data);
            result.put("errors", errors);
            return result;
        }

        ImportRow withError(String message) {
            List<String> nextErrors = new ArrayList<>(errors);
            nextErrors.add(message);
            return new ImportRow(rowIndex, false, data, nextErrors, refs);
        }
    }
}
