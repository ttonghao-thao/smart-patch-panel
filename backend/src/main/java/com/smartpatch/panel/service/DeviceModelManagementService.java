package com.smartpatch.panel.service;

import com.smartpatch.panel.config.StorageProperties;
import com.smartpatch.panel.rack.DevicePanelImage;
import com.smartpatch.panel.rack.DevicePortProvisioningService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
@Slf4j
@RequiredArgsConstructor
public class DeviceModelManagementService {

    private static final Set<String> PANELS = Set.of("ELECTRONIC_PATCH_PANEL", "PASSIVE_PATCH_PANEL");
    private static final Set<String> SPECIALIZED_DEVICE_TYPES = Set.of("SWITCH", "ELECTRONIC_PATCH_PANEL", "DTU", "CABLE_MANAGER");
    private static final String REAR_IMAGE_FOLDER = "device-panel-rears";
    private static final int MAX_PORT_COUNT = 256;
    private static final int RACK_FRONT_WIDTH = 1000;
    private static final int RACK_UNIT_PIXEL_HEIGHT = 120;
    private static final double EPSILON = 0.0000001;
    private static final Pattern VERSIONED_SAMPLE_HEIGHT = Pattern.compile("-(\\d{1,2})u-[0-9a-f-]{36}-rack-front\\.png$");

    private final JdbcTemplate jdbcTemplate;
    private final DevicePortProvisioningService devicePortProvisioningService;
    private final StorageProperties storageProperties;

    public Map<String, Object> catalog() {
        List<Map<String, Object>> records = jdbcTemplate.queryForList("""
            select model.*, brand.code as brand_code, brand.name as brand_name,
                   (select count(*) from device_model_ports model_port
                    where model_port.model_id = model.id and model_port.visual_role = 'PORT') as actual_port_count,
                   (select count(*) from devices device where device.model_id = model.id) as device_count
            from device_models model
            join device_brands brand on brand.id = model.brand_id
            order by model.device_category, brand.name, model.model_code, model.id
            """);
        return Map.of("records", records, "total", records.size());
    }

    @Transactional
    public Map<String, Object> createDraft(Map<String, Object> payload) {
        ModelValues values = modelValues(payload, false);
        assertModelCodeUnique(values.modelCode(), null);
        try {
            Long id = jdbcTemplate.queryForObject("""
                insert into device_models(
                    brand_id, model_code, device_category, panel_image_url, port_count,
                    u_height, panel_layout, system_default, standard_width, standard_height,
                    configuration_status, version, configured_at, remark, panel_medium
                ) values (?, ?, ?, null, ?, ?, ?, false, 1000, ?, 'DRAFT', 0, null, ?, ?)
                returning id
                """, Long.class,
                values.brandId(), values.modelCode(), values.deviceCategory(), values.portCount(),
                values.uHeight(), values.panelLayout(), values.standardHeight(), values.remark(), values.panelMedium());
            return requireModel(id);
        } catch (DataIntegrityViolationException exception) {
            throw integrityFailure(exception);
        }
    }

    @Transactional
    public Map<String, Object> saveConfiguration(Long id, Map<String, Object> payload) {
        return saveConfiguration(id, payload, true);
    }

    @Transactional
    public Map<String, Object> savePanelConfiguration(Long id, Map<String, Object> payload) {
        return saveConfiguration(id, payload, false);
    }

    private Map<String, Object> saveConfiguration(Long id, Map<String, Object> payload, boolean allowMasterChanges) {
        Map<String, Object> existing = lockModel(id);
        int expectedVersion = requiredInt(payload.get("expectedVersion"), "缺少型号版本，请刷新后重试");
        assertVersion(existing, expectedVersion);

        Map<String, Object> effectivePayload = new LinkedHashMap<>(payload);
        if (!allowMasterChanges) {
            if (payload.containsKey("supports_rfid") || payload.containsKey("panel_medium")
                && !Objects.equals(payload.get("panel_medium"), existing.get("panel_medium"))) {
                throw badRequest("请通过型号完整配置修改配线架属性");
            }
            effectivePayload.remove("supports_rfid");
            effectivePayload.remove("panel_medium");
            effectivePayload.put("brand_id", existing.get("brand_id"));
            effectivePayload.put("model_code", existing.get("model_code"));
            effectivePayload.put("device_category", existing.get("device_category"));
            effectivePayload.put("u_height", existing.get("u_height"));
            effectivePayload.put("panel_layout", existing.get("panel_layout"));
            effectivePayload.put("remark", existing.get("remark"));
        }
        if (!effectivePayload.containsKey("panel_medium") && PANELS.contains(text(effectivePayload.get("device_category")).toUpperCase(Locale.ROOT))
            && existing.get("panel_medium") != null) {
            effectivePayload.put("panel_medium", existing.get("panel_medium"));
        }
        List<PortValues> ports = portValues(effectivePayload);
        ModelValues values = modelValues(effectivePayload, true, ports.size());
        if (StringUtils.hasText(values.panelImageUrl())) {
            validatePanelImage(values);
        }
        assertModelCodeUnique(values.modelCode(), id);
        validateInUseModelChanges(id, existing, values);
        validatePanelPorts(id, values, ports);
        Set<Long> removedPortIds = validateRemovedPorts(id, ports, effectivePayload);

        replacePorts(id, ports, removedPortIds);
        int updated;
        try {
            updated = jdbcTemplate.update("""
                update device_models
                set brand_id = ?, model_code = ?, device_category = ?, panel_image_url = ?,
                    port_count = ?, u_height = ?, panel_layout = ?, standard_width = ?, standard_height = ?,
                    configuration_status = 'READY', version = version + 1, configured_at = now(),
                    remark = ?, panel_medium = ?, updated_at = now()
                where id = ? and version = ?
                """,
                values.brandId(), values.modelCode(), values.deviceCategory(), values.panelImageUrl(),
                values.portCount(), values.uHeight(), values.panelLayout(), values.standardWidth(), values.standardHeight(),
                values.remark(), values.panelMedium(), id, expectedVersion);
        } catch (DataIntegrityViolationException exception) {
            throw integrityFailure(exception);
        }
        if (updated != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "设备型号已被其他操作更新，请刷新后重试");
        }
        jdbcTemplate.update("""
            update devices
            set model = ?, u_height = ?, updated_at = now()
            where model_id = ?
            """, values.modelCode(), values.uHeight(), id);
        if (!"CABLE_MANAGER".equals(values.deviceCategory()) && !"FIBER".equals(values.panelMedium())) {
            devicePortProvisioningService.provisionPortsForModel(id);
        }
        return requireModel(id);
    }

    @Transactional(rollbackFor = IOException.class)
    public Map<String, Object> replaceRearImage(Long id, int expectedVersion, MultipartFile file) throws IOException {
        Map<String, Object> model = lockModel(id);
        assertVersion(model, expectedVersion);
        int height = positiveInt(model.get("u_height"), 1);
        var sample = DevicePanelImage.prepare(file, height, storageProperties.getMaxFileSizeBytes(), "背面样张");
        String filename = UUID.randomUUID() + ".png";
        Path target = Path.of(storageProperties.getLocalPath(), REAR_IMAGE_FOLDER, filename);
        DevicePanelImage.write(sample.image(), target);
        removeRearImageAfterRollback(target);
        String url = "/uploads/" + REAR_IMAGE_FOLDER + "/" + filename;
        jdbcTemplate.update("""
            update device_models
            set panel_rear_image_url = ?, version = version + 1, updated_at = now()
            where id = ?
            """, url, id);
        return Map.of("id", id, "panel_rear_image_url", url, "version", expectedVersion + 1);
    }

    private void assertVersion(Map<String, Object> model, int expectedVersion) {
        if (expectedVersion != integer(model.get("version"), 0)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "设备型号已被其他操作更新，请刷新后重试");
        }
    }

    private void removeRearImageAfterRollback(Path target) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    try {
                        Files.deleteIfExists(target);
                    } catch (IOException error) {
                        log.warn("无法清理已回滚的背面样张 {}", target.getFileName(), error);
                    }
                }
            }
        });
    }

    @Transactional
    public Map<String, Object> delete(Long id) {
        Map<String, Object> model = lockModel(id);
        if (Boolean.TRUE.equals(model.get("system_default"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "系统默认设备型号不可删除");
        }
        Long deviceCount = jdbcTemplate.queryForObject(
            "select count(*) from devices where model_id = ?", Long.class, id);
        if ((deviceCount != null && deviceCount > 0) || panelReferenced(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该设备型号已被设备实例使用，不能删除");
        }
        jdbcTemplate.update("delete from device_models where id = ?", id);
        return Map.of("deleted", true, "id", id);
    }

    private Map<String, Object> lockModel(Long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
            "select * from device_models where id = ? for update", id);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设备型号不存在");
        }
        return rows.get(0);
    }

    private Map<String, Object> requireModel(Long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
            select model.*, brand.code as brand_code, brand.name as brand_name,
                   (select count(*) from device_model_ports model_port
                    where model_port.model_id = model.id and model_port.visual_role = 'PORT') as actual_port_count,
                   (select count(*) from devices device where device.model_id = model.id) as device_count
            from device_models model
            join device_brands brand on brand.id = model.brand_id
            where model.id = ?
            """, id);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设备型号不存在");
        }
        return rows.get(0);
    }

    private ModelValues modelValues(Map<String, Object> payload, boolean requireImage) {
        return modelValues(payload, requireImage, null);
    }

    private ModelValues modelValues(Map<String, Object> payload, boolean requireImage, Integer confirmedPortCount) {
        Long brandId = nullableLong(payload.get("brand_id"));
        if (brandId == null) {
            throw badRequest("请选择设备品牌");
        }
        Long brandCount = jdbcTemplate.queryForObject("select count(*) from device_brands where id = ?", Long.class, brandId);
        if (brandCount == null || brandCount == 0) {
            throw badRequest("所选设备品牌不存在，请刷新后重试");
        }
        String modelCode = requiredText(payload.get("model_code"), "设备型号不能为空", 128).toUpperCase(Locale.ROOT);
        String deviceCategory = requiredText(payload.get("device_category"), "设备类型不能为空", 64).toUpperCase(Locale.ROOT);
        String medium = null;
        if (PANELS.contains(deviceCategory)) {
            if (payload.containsKey("supports_rfid")) {
                if (!(payload.get("supports_rfid") instanceof Boolean rfid)) throw badRequest("请选择是否支持 RFID");
                deviceCategory = rfid ? "ELECTRONIC_PATCH_PANEL" : "PASSIVE_PATCH_PANEL";
            }
            medium = text(payload.getOrDefault("panel_medium", "COPPER"));
            if (!Set.of("COPPER", "FIBER").contains(medium)) throw badRequest("请选择铜缆或光纤介质");
        } else if (payload.get("panel_medium") != null || payload.containsKey("supports_rfid")) {
            throw badRequest("仅配线架型号可配置 RFID 和传输介质");
        }
        boolean specialized = SPECIALIZED_DEVICE_TYPES.contains(deviceCategory);
        boolean supportsPorts = specialized ? !"CABLE_MANAGER".equals(deviceCategory) : jdbcTemplate.queryForList(
            "select supports_ports from device_types where code = ? for share", Boolean.class, deviceCategory
        ).stream().findFirst().orElseThrow(() -> badRequest("设备类型不存在"));
        boolean cableManager = "CABLE_MANAGER".equals(deviceCategory);
        int portCount = cableManager ? 0 : confirmedPortCount == null
            ? requiredInt(payload.get("port_count"), "端口数量不能为空")
            : confirmedPortCount;
        if (portCount < ((specialized || "PASSIVE_PATCH_PANEL".equals(deviceCategory)) && supportsPorts ? 1 : 0) || portCount > MAX_PORT_COUNT
            || (!supportsPorts && portCount != 0)) {
            throw badRequest("端口数量不符合该设备类型的配置要求");
        }
        int uHeight = requiredInt(payload.get("u_height"), "设备高度不能为空");
        if (uHeight < 1 || uHeight > 42 || specialized && !DevicePanelImage.STANDARD_U_HEIGHTS.contains(uHeight)) {
            throw badRequest("设备高度超出该类型允许的 U 位范围");
        }
        String panelImageUrl = text(payload.get("panel_image_url"));
        if (requireImage && (specialized || portCount > 0) && !StringUtils.hasText(panelImageUrl)) {
            throw badRequest("请先上传设备正面样张");
        }
        String panelLayout = !specialized || "FIBER".equals(medium) ? "GENERIC" : cableManager ? "CABLE_MANAGER" : text(payload.get("panel_layout"));
        if (!StringUtils.hasText(panelLayout)) {
            panelLayout = defaultLayout(deviceCategory);
        }
        String remark = text(payload.get("remark"));
        if (remark.length() > 500) {
            throw badRequest("备注不能超过500个字符");
        }
        int standardWidth = RACK_FRONT_WIDTH;
        int standardHeight = RACK_UNIT_PIXEL_HEIGHT * uHeight;
        return new ModelValues(
            brandId, modelCode, deviceCategory, medium, panelImageUrl, portCount, uHeight,
            panelLayout, standardWidth, standardHeight, remark);
    }

    private void assertModelCodeUnique(String modelCode, Long excludedId) {
        Long count = excludedId == null
            ? jdbcTemplate.queryForObject("select count(*) from device_models where lower(model_code) = lower(?)", Long.class, modelCode)
            : jdbcTemplate.queryForObject("select count(*) from device_models where lower(model_code) = lower(?) and id <> ?", Long.class, modelCode, excludedId);
        if (count != null && count > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "设备型号已存在");
        }
    }

    private void validatePanelImage(ModelValues values) {
        String imageUrl = values.panelImageUrl();
        if (imageUrl.startsWith("/uploads/device-panels/")) {
            String fileName = imageUrl.substring("/uploads/device-panels/".length());
            if (!fileName.matches("[a-z0-9_-]+(?:-rack-front)?\\.png")) {
                throw badRequest("上传样张路径无效，请重新上传");
            }
            var sampleHeight = VERSIONED_SAMPLE_HEIGHT.matcher(fileName);
            if (sampleHeight.find() && Integer.parseInt(sampleHeight.group(1)) != values.uHeight()) {
                throw badRequest("正面样张与型号高度不一致，请重新上传");
            }
            return;
        }
        if ("FIBER".equals(values.panelMedium())) throw badRequest("请上传光纤配线架的实际样张");
        if (!imageUrl.equals(DevicePanelImage.defaultFrontUrl(values.deviceCategory(), values.uHeight()))) {
            throw badRequest("默认样张与设备类型或高度不匹配");
        }
    }

    private void validatePanelPorts(Long id, ModelValues model, List<PortValues> ports) {
        if (model.panelMedium() == null) return;
        boolean fiber = "FIBER".equals(model.panelMedium());
        var allowed = devicePortProvisioningService.compatiblePanelInterfaces(model.panelMedium());
        // Retain legacy copper ports only when their identity and type are unchanged.
        Map<Long, String> legacy = new LinkedHashMap<>();
        if (!fiber) {
            jdbcTemplate.queryForList("""
                select p.id, p.port_type from device_model_ports p join device_models m on m.id = p.model_id
                where m.id = ? and m.panel_medium = 'COPPER'
                """, id).forEach(row -> legacy.put(((Number) row.get("id")).longValue(), (String) row.get("port_type")));
        }
        for (PortValues port : ports) {
            if (port.type() != null && allowed.contains(port.type())) continue;
            if (legacy.containsKey(port.id()) && Objects.equals(legacy.get(port.id()), port.type())) continue;
            throw badRequest("端口“" + port.name() + "”请选择" + (fiber ? "光纤接口（如 LC、SC）" : "铜缆接口（如 RJ45）"));
        }
    }

    private boolean panelReferenced(Long id) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
            select exists(select from dtu_controllers where default_panel_model_id = ?)
                or exists(select from nms_patch_panels where model_id = ?)
            """, Boolean.class, id, id));
    }

    private void validateInUseModelChanges(Long id, Map<String, Object> existing, ModelValues values) {
        Long deviceCount = jdbcTemplate.queryForObject("select count(*) from devices where model_id = ?", Long.class, id);
        if ((existing.get("panel_medium") != null || values.panelMedium() != null)
            && (!Objects.equals(existing.get("panel_medium"), values.panelMedium())
                || !Objects.equals(existing.get("device_category"), values.deviceCategory()))
            && ((deviceCount != null && deviceCount > 0) || panelReferenced(id))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "设备或 DTU 已使用此型号，不能修改类型、RFID 或传输介质");
        }
        if (deviceCount == null || deviceCount == 0) {
            return;
        }
        if (!Objects.equals(text(existing.get("device_category")), values.deviceCategory())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "使用中的设备型号不能修改设备类型");
        }
        int oldHeight = integer(existing.get("u_height"), 1);
        if (oldHeight != values.uHeight()) {
            Long installedCount = jdbcTemplate.queryForObject(
                "select count(*) from devices where model_id = ? and rack_id is not null", Long.class, id);
            if (installedCount != null && installedCount > 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "该型号已有上架设备，不能直接修改U高度");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private List<PortValues> portValues(Map<String, Object> payload) {
        Object rawPorts = payload.get("ports");
        if ("CABLE_MANAGER".equalsIgnoreCase(text(payload.get("device_category")))) {
            if (!(rawPorts instanceof List<?> list) || !list.isEmpty()) {
                throw badRequest("理线架不允许配置端口，请提交空端口列表");
            }
            return List.of();
        }
        if (!(rawPorts instanceof List<?> list)) {
            throw badRequest("端口识别结果不能为空");
        }
        if ((list.isEmpty() && SPECIALIZED_DEVICE_TYPES.contains(text(payload.get("device_category")))) || list.size() > MAX_PORT_COUNT) {
            throw badRequest("确认端口数量必须在1到256之间");
        }
        List<PortValues> ports = new ArrayList<>();
        Set<Integer> orders = new HashSet<>();
        Set<String> names = new HashSet<>();
        Set<Long> ids = new HashSet<>();
        for (int index = 0; index < list.size(); index++) {
            if (!(list.get(index) instanceof Map<?, ?> rawPort)) {
                throw badRequest("第" + (index + 1) + "个端口数据格式无效");
            }
            Map<String, Object> port = (Map<String, Object>) rawPort;
            Long portId = nullableLong(port.get("id"));
            if (portId != null && !ids.add(portId)) {
                throw badRequest("端口记录重复，请刷新后重试");
            }
            String portName = requiredText(port.get("port_name"), "端口名称不能为空", 128);
            if (!names.add(portName.toUpperCase(Locale.ROOT))) {
                throw badRequest("同一型号内端口名称不能重复：" + portName);
            }
            String portType = portId == null
                ? requiredText(port.get("port_type"), "端口类型不能为空", 64)
                : Objects.toString(port.get("port_type"), null);
            String purpose = StringUtils.hasText(text(port.get("port_purpose"))) ? text(port.get("port_purpose")) : null;
            if (purpose != null && !DevicePortProvisioningService.PORT_PURPOSES.contains(purpose)) {
                throw badRequest("端口用途无效：" + purpose);
            }
            int portOrder = requiredInt(port.get("port_order"), "端口顺序不能为空");
            if (portOrder < 1 || portOrder > MAX_PORT_COUNT || !orders.add(portOrder)) {
                throw badRequest("端口顺序必须是1到256之间的不重复正整数");
            }
            double xRatio = ratio(port, "xRatio", "x_ratio", "x", "originalWidth", "original_width");
            double yRatio = ratio(port, "yRatio", "y_ratio", "y", "originalHeight", "original_height");
            double widthRatio = ratio(port, "widthRatio", "width_ratio", "width", "originalWidth", "original_width");
            double heightRatio = ratio(port, "heightRatio", "height_ratio", "height", "originalHeight", "original_height");
            if (widthRatio <= 0 || heightRatio <= 0
                || xRatio < 0 || yRatio < 0
                || xRatio + widthRatio > 1 + EPSILON
                || yRatio + heightRatio > 1 + EPSILON) {
                throw badRequest("端口“" + portName + "”坐标超出设备样张范围");
            }
            int originalWidth = positiveInt(first(port, "originalWidth", "original_width"), 1000);
            int originalHeight = positiveInt(first(port, "originalHeight", "original_height"), 120);
            Double indicatorX = nullableDouble(port.get("indicator_center_x"));
            Double indicatorY = nullableDouble(port.get("indicator_center_y"));
            Double indicatorSize = nullableDouble(port.get("indicator_size"));
            ports.add(new PortValues(
                portId, portName, portType, purpose, portOrder,
                integer(port.get("row_no"), 1), integer(port.get("col_no"), portOrder),
                xRatio, yRatio, widthRatio, heightRatio, originalWidth, originalHeight,
                indicatorX, indicatorY, indicatorSize));
        }
        return ports;
    }

    private Set<Long> validateRemovedPorts(Long modelId, List<PortValues> ports, Map<String, Object> payload) {
        Set<Long> existingIds = new LinkedHashSet<>(jdbcTemplate.queryForList(
            "select id from device_model_ports where model_id = ? and visual_role = 'PORT'", Long.class, modelId));
        Set<Long> incomingIds = ports.stream().map(PortValues::id).filter(Objects::nonNull)
            .collect(java.util.stream.Collectors.toSet());
        if (!existingIds.containsAll(incomingIds)) {
            throw badRequest("端口数据不属于当前设备型号，请刷新后重试");
        }
        Set<Long> removedIds = new LinkedHashSet<>(existingIds);
        removedIds.removeAll(incomingIds);
        Set<Long> requestedRemovedIds = longSet(payload.get("removed_port_ids"));
        if (!existingIds.containsAll(requestedRemovedIds) || !removedIds.equals(requestedRemovedIds)) {
            throw badRequest("端口删除范围与当前型号不一致，请刷新后只删除指定端口");
        }
        if (removedIds.isEmpty()) {
            return removedIds;
        }
        Long affectedDevices = jdbcTemplate.queryForObject("""
            select count(distinct port.device_id)
            from ports port
            where port.model_port_id in (%s)
            """.formatted(placeholders(removedIds.size())), Long.class, removedIds.toArray());
        if (affectedDevices != null && affectedDevices > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该型号已有设备实例使用被删除的端口，不能直接移除端口");
        }
        return removedIds;
    }

    private void replacePorts(Long modelId, List<PortValues> ports, Set<Long> removedPortIds) {
        for (Long removedPortId : removedPortIds) {
            jdbcTemplate.update("delete from device_model_ports where id = ? and model_id = ?", removedPortId, modelId);
        }
        for (PortValues port : ports) {
            double x = port.xRatio() * port.originalWidth();
            double y = port.yRatio() * port.originalHeight();
            double width = port.widthRatio() * port.originalWidth();
            double height = port.heightRatio() * port.originalHeight();
            double centerXPercent = (port.xRatio() + port.widthRatio() / 2) * 100;
            double centerYPercent = (port.yRatio() + port.heightRatio() / 2) * 100;
            Double indicatorXPercent = port.indicatorX() == null ? null : port.indicatorX() * 100 / port.originalWidth();
            Double indicatorYPercent = port.indicatorY() == null ? null : port.indicatorY() * 100 / port.originalHeight();
            if (port.id() == null) {
                jdbcTemplate.update("""
                    insert into device_model_ports(
                        model_id, port_name, port_type, port_purpose, port_order, row_no, col_no,
                        x_percent, y_percent, width_percent, height_percent,
                        original_width, original_height, x_px, y_px, width_px, height_px,
                        x_ratio, y_ratio, width_ratio, height_ratio,
                        indicator_x_percent, indicator_y_percent, indicator_size_percent,
                        visual_role, status
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PORT', 'TEMPLATE')
                    """,
                    modelId, port.name(), port.type(), Objects.requireNonNullElse(port.purpose(), "UNKNOWN"), port.order(), port.row(), port.column(),
                    centerXPercent, centerYPercent, port.widthRatio() * 100, port.heightRatio() * 100,
                    port.originalWidth(), port.originalHeight(), x, y, width, height,
                    port.xRatio(), port.yRatio(), port.widthRatio(), port.heightRatio(),
                    indicatorXPercent, indicatorYPercent, port.indicatorSize());
            } else {
                jdbcTemplate.update("""
                    update device_model_ports
                    set port_name = ?, port_type = ?, port_purpose = coalesce(?, port_purpose), port_order = ?, row_no = ?, col_no = ?,
                        x_percent = ?, y_percent = ?, width_percent = ?, height_percent = ?,
                        original_width = ?, original_height = ?, x_px = ?, y_px = ?, width_px = ?, height_px = ?,
                        x_ratio = ?, y_ratio = ?, width_ratio = ?, height_ratio = ?,
                        indicator_x_percent = ?, indicator_y_percent = ?, indicator_size_percent = ?,
                        visual_role = 'PORT', status = 'TEMPLATE', updated_at = now()
                    where id = ? and model_id = ?
                    """,
                    port.name(), port.type(), port.purpose(), port.order(), port.row(), port.column(),
                    centerXPercent, centerYPercent, port.widthRatio() * 100, port.heightRatio() * 100,
                    port.originalWidth(), port.originalHeight(), x, y, width, height,
                    port.xRatio(), port.yRatio(), port.widthRatio(), port.heightRatio(),
                    indicatorXPercent, indicatorYPercent, port.indicatorSize(), port.id(), modelId);
            }
        }
    }

    private double ratio(Map<String, Object> port, String camelKey, String snakeKey, String pixelKey, String camelSizeKey, String snakeSizeKey) {
        Double direct = nullableDouble(first(port, camelKey, snakeKey));
        if (direct != null) {
            return direct;
        }
        Double pixel = nullableDouble(port.get(pixelKey));
        double size = positiveDouble(first(port, camelSizeKey, snakeSizeKey), 1);
        return pixel == null ? 0 : pixel / size;
    }

    private Object first(Map<String, Object> values, String... keys) {
        for (String key : keys) {
            if (values.get(key) != null) {
                return values.get(key);
            }
        }
        return null;
    }

    private String defaultLayout(String category) {
        return switch (category) {
            case "DTU" -> "DTU_RACK_1U";
            case "ELECTRONIC_PATCH_PANEL" -> "ELECTRONIC_PATCH_24";
            default -> "SWITCH_24_4";
        };
    }

    private String placeholders(int count) {
        return String.join(",", java.util.Collections.nCopies(count, "?"));
    }

    private String requiredText(Object value, String message, int maxLength) {
        String result = text(value);
        if (!StringUtils.hasText(result)) {
            throw badRequest(message);
        }
        if (result.length() > maxLength) {
            throw badRequest(message.replace("不能为空", "不能超过" + maxLength + "个字符"));
        }
        return result;
    }

    private String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private int requiredInt(Object value, String message) {
        if (value == null || String.valueOf(value).isBlank()) {
            throw badRequest(message);
        }
        try {
            return value instanceof Number number ? number.intValue() : Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException exception) {
            throw badRequest(message);
        }
    }

    private int integer(Object value, int fallback) {
        if (value == null || String.valueOf(value).isBlank()) {
            return fallback;
        }
        try {
            return value instanceof Number number ? number.intValue() : Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    private int positiveInt(Object value, int fallback) {
        return Math.max(1, integer(value, fallback));
    }

    private double positiveDouble(Object value, double fallback) {
        Double result = nullableDouble(value);
        return result == null || result <= 0 ? fallback : result;
    }

    private Long nullableLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private Set<Long> longSet(Object value) {
        if (!(value instanceof List<?> values)) {
            return Set.of();
        }
        Set<Long> result = new LinkedHashSet<>();
        for (Object item : values) {
            Long id = nullableLong(item);
            if (id == null || !result.add(id)) {
                throw badRequest("待删除端口ID无效或重复");
            }
        }
        return result;
    }

    private Double nullableDouble(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private ResponseStatusException integrityFailure(DataIntegrityViolationException exception) {
        String message = String.valueOf(exception.getMostSpecificCause().getMessage());
        if (message.contains("uk_device_models_model_code")) {
            return new ResponseStatusException(HttpStatus.CONFLICT, "设备型号已存在", exception);
        }
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备型号数据不满足唯一性或关联约束", exception);
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private record ModelValues(
        Long brandId,
        String modelCode,
        String deviceCategory,
        String panelMedium,
        String panelImageUrl,
        int portCount,
        int uHeight,
        String panelLayout,
        int standardWidth,
        int standardHeight,
        String remark
    ) {
    }

    private record PortValues(
        Long id,
        String name,
        String type,
        String purpose,
        int order,
        int row,
        int column,
        double xRatio,
        double yRatio,
        double widthRatio,
        double heightRatio,
        int originalWidth,
        int originalHeight,
        Double indicatorX,
        Double indicatorY,
        Double indicatorSize
    ) {
    }
}
