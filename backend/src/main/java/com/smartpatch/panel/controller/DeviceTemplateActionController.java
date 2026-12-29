package com.smartpatch.panel.controller;

import com.smartpatch.panel.config.StorageProperties;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import com.smartpatch.panel.mapper.DeviceMapper;
import com.smartpatch.panel.rack.DevicePanelImage;
import com.smartpatch.panel.rack.DevicePanelTemplateService;
import com.smartpatch.panel.rack.DevicePortProvisioningService;
import com.smartpatch.panel.rack.Rj45PortDetector;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;

@RestController
@RequestMapping("/api/device-models")
@RequiredArgsConstructor
public class DeviceTemplateActionController {
    private static final double PANEL_IMAGE_WIDTH = 2172.0;
    private static final double PANEL_IMAGE_HEIGHT = 724.0;
    private static final int RACK_FRONT_WIDTH = 1000;
    private static final int RACK_FRONT_HEIGHT = 120;
    private static final String RACK_FRONT_SUFFIX = "-rack-front";

    private final JdbcTemplate jdbcTemplate;
    private final DeviceMapper deviceMapper;
    private final DevicePanelTemplateService devicePanelTemplateService;
    private final DevicePortProvisioningService devicePortProvisioningService;
    private final StorageProperties storageProperties;
    private final Rj45PortDetector rj45PortDetector;

    private record PortGeometry(
        int originalWidth,
        int originalHeight,
        double x,
        double y,
        double width,
        double height,
        double centerXPercent,
        double centerYPercent,
        double widthPercent,
        double heightPercent,
        double xRatio,
        double yRatio,
        double widthRatio,
        double heightRatio
    ) {
    }

    @GetMapping("/{id}/visual-editor")
    public Map<String, Object> visualEditor(@PathVariable Long id) {
        Map<String, Object> model = withImageAliases(jdbcTemplate.queryForMap(
            """
                select dm.*, db.code as brand_code, db.name as brand_name, db.name as vendor,
                       (select count(*) from device_model_ports model_port
                        where model_port.model_id = dm.id and model_port.visual_role = 'PORT') as actual_port_count,
                       (select count(*) from devices device where device.model_id = dm.id) as device_count,
                       (exists(select from dtu_controllers where default_panel_model_id = dm.id)
                        or exists(select from nms_patch_panels where model_id = dm.id)) as panel_referenced
                from device_models dm
                left join device_brands db on db.id = dm.brand_id
                where dm.id = ?
                """,
            id
        ));
        return Map.of(
            "model", model,
            "ports", jdbcTemplate.queryForList("select * from device_model_ports where model_id = ? order by row_no, port_order, id", id)
                .stream()
                .map(this::withOriginalCoordinates)
                .toList()
        );
    }

    @GetMapping("/supported-types")
    public Map<String, Object> supportedTypes() {
        return Map.of(
            "sampleWidth", DevicePanelImage.WIDTH,
            "sampleHeightPerU", DevicePanelImage.HEIGHT_PER_U,
            "standardUHeights", DevicePanelImage.STANDARD_U_HEIGHTS.stream().sorted().toList(),
            "types", java.util.List.of(
                supportedType("理线架", "CABLE_MANAGER", "CABLE-1U"),
                supportedType("DTU", "DTU", "ws-0"),
                supportedType("配线架", "ELECTRONIC_PATCH_PANEL", "panel-x"),
                supportedType("交换机", "SWITCH", "switch-s")
            ),
            "samples", java.util.List.of(
                defaultSample("理线架 1U", "CABLE_MANAGER", 1),
                defaultSample("DTU 1U", "DTU", 1),
                defaultSample("配线架 1U 24口", "ELECTRONIC_PATCH_PANEL", 1),
                defaultSample("交换机 1U 24口", "SWITCH", 1),
                defaultSample("交换机 2U 48口", "SWITCH", 2)
            )
        );
    }

    private Map<String, Object> supportedType(String label, String type, String defaultModelCode) {
        return Map.of("label", label, "value", type, "defaultModelCode", defaultModelCode,
            "defaultImage", DevicePanelImage.defaultFrontUrl(type, 1));
    }

    private Map<String, Object> defaultSample(String label, String type, int uHeight) {
        return Map.of("label", label, "deviceType", type, "uHeight", uHeight,
            "imageUrl", DevicePanelImage.defaultFrontUrl(type, uHeight),
            "width", DevicePanelImage.WIDTH, "height", uHeight * DevicePanelImage.HEIGHT_PER_U);
    }

    private Map<String, Object> withImageAliases(Map<String, Object> model) {
        Map<String, Object> result = new LinkedHashMap<>(model);
        Object imageUrl = model.get("panel_image_url");
        result.put("originalImageUrl", imageUrl);
        result.put("rackFrontImageUrl", rackFrontImageUrl(string(imageUrl)));
        result.put("standard_width", RACK_FRONT_WIDTH);
        result.put("standard_height", RACK_FRONT_HEIGHT * Math.max(1, toInt(model.get("u_height"), 1)));
        return result;
    }

    @PostMapping("/templates")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    public Map<String, Object> createTemplate(@RequestBody Map<String, Object> payload) {
        assertLegacyTemplateSupported(payload);
        Map<String, Object> values = validateTemplatePayload(payload, false);
        try {
            Long id = jdbcTemplate.queryForObject(
                """
                    insert into device_models(
                        brand_id, model_code, device_category, panel_image_url, port_count,
                        u_height, panel_layout, system_default, standard_width, standard_height, remark
                    )
                    values (?, ?, ?, ?, ?, ?, ?, false, ?, ?, ?)
                    returning id
                    """,
                Long.class,
                values.get("brand_id"),
                values.get("model_code"),
                values.get("device_category"),
                values.get("panel_image_url"),
                values.get("port_count"),
                values.get("u_height"),
                values.get("panel_layout"),
                values.get("standard_width"),
                values.get("standard_height"),
                values.get("remark")
            );
            return visualEditor(id);
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "型号ID已存在，请更换型号ID", ex);
        }
    }

    @PutMapping("/templates/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    public Map<String, Object> updateTemplate(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        Map<String, Object> existing = jdbcTemplate.queryForMap("select * from device_models where id = ? for update", id);
        if ("FIBER".equals(existing.get("panel_medium"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请通过设备型号管理配置光纤配线架");
        }
        assertLegacyTemplateSupported(Map.of("device_category", existing.get("device_category")));
        assertLegacyTemplateSupported(payload);
        Map<String, Object> merged = new LinkedHashMap<>(existing);
        merged.putAll(payload);
        Map<String, Object> values = validateTemplatePayload(merged, Boolean.TRUE.equals(existing.get("system_default")));
        if (!values.get("device_category").equals(existing.get("device_category"))
            && (existing.get("panel_medium") != null || isPanel(string(values.get("device_category"))))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请通过设备型号管理修改配线架类型");
        }
        jdbcTemplate.update(
            """
                update device_models
                set brand_id = ?,
                    model_code = ?,
                    device_category = ?,
                    panel_image_url = ?,
                    port_count = ?,
                    u_height = ?,
                    panel_layout = ?,
                    standard_width = ?,
                    standard_height = ?,
                    remark = ?,
                    updated_at = now()
                where id = ?
                """,
            values.get("brand_id"),
            values.get("model_code"),
            values.get("device_category"),
            values.get("panel_image_url"),
            values.get("port_count"),
            values.get("u_height"),
            values.get("panel_layout"),
            values.get("standard_width"),
            values.get("standard_height"),
            values.get("remark"),
            id
        );
        jdbcTemplate.update("update devices set u_height = ?, updated_at = now() where model_id = ?", values.get("u_height"), id);
        return visualEditor(id);
    }

    @DeleteMapping("/templates/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    public Map<String, Object> deleteTemplate(@PathVariable Long id) {
        Long count = jdbcTemplate.queryForObject("select count(*) from device_models where id = ? and system_default = true", Long.class, id);
        if (count != null && count > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "系统默认设备模板不可删除");
        }
        if (!jdbcTemplate.queryForList("""
            select id from device_models m where m.id = ? and panel_medium is not null and
                (exists(select from devices where model_id = m.id)
                or exists(select from dtu_controllers where default_panel_model_id = m.id)
                or exists(select from nms_patch_panels where model_id = m.id))
            """, Long.class, id).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "设备或 DTU 已使用此配线架型号，不能删除");
        }
        int deleted = jdbcTemplate.update("delete from device_models where id = ?", id);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设备模板不存在");
        }
        return Map.of("deleted", true, "id", id);
    }

    @PostMapping("/panel-image")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> uploadPanelImage(
        @RequestParam Long modelId,
        @RequestParam(required = false) Integer uHeight,
        @RequestParam("file") MultipartFile file
    ) throws IOException {
        List<Map<String, Object>> models = jdbcTemplate.queryForList(
            "select model_code, device_category, u_height from device_models where id = ?", modelId);
        if (models.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设备型号不存在");
        }
        Map<String, Object> model = models.get(0);
        String deviceType = string(model.get("device_category"));
        String modelCode = string(model.get("model_code"));
        int savedHeight = toInt(model.get("u_height"), 1);
        int targetHeight = uHeight == null ? savedHeight : uHeight;
        if (targetHeight != savedHeight) {
            var auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || auth.getAuthorities().stream().noneMatch(authority ->
                Set.of("ROLE_ADMIN", "ROLE_SUPER_ADMIN").contains(authority.getAuthority()))) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "当前账号不能修改样张对应的设备高度");
            }
        }
        boolean specialized = Set.of("SWITCH", "DTU", "ELECTRONIC_PATCH_PANEL", "CABLE_MANAGER").contains(deviceType);
        if (targetHeight < 1 || targetHeight > 42 || specialized && !DevicePanelImage.STANDARD_U_HEIGHTS.contains(targetHeight)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备样张高度超出该类型允许的 U 位范围");
        }
        String normalizedType = normalizeType(deviceType).toLowerCase(Locale.ROOT).replace("electronic_patch_panel", "panel")
            .replaceAll("[^a-z0-9_-]", "-");
        String normalizedModelCode = required(modelCode, "型号ID不能为空").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "-");
        var sample = DevicePanelImage.prepare(file, targetHeight, storageProperties.getMaxFileSizeBytes(), "正面样张");
        Path directory = Path.of(storageProperties.getLocalPath(), "device-panels").toAbsolutePath().normalize();
        // The new sample is a draft until the configuration transaction selects its URL.
        String fileName = normalizedType + "-" + normalizedModelCode + "-" + targetHeight + "u-" + UUID.randomUUID() + ".png";
        String rackFrontFileName = rackFrontFileName(fileName);
        Path rackFrontTarget = directory.resolve(rackFrontFileName).normalize();
        if (!rackFrontTarget.startsWith(directory)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid rack front upload path");
        }
        DevicePanelImage.write(sample.image(), rackFrontTarget);
        String normalizedUrl = "/uploads/device-panels/" + rackFrontFileName;
        return Map.of(
            "url", normalizedUrl,
            "originalImageUrl", normalizedUrl,
            "rackFrontImageUrl", normalizedUrl,
            "fileName", rackFrontFileName,
            "width", sample.image().getWidth(),
            "height", sample.image().getHeight(),
            "originalWidth", sample.originalWidth(),
            "originalHeight", sample.originalHeight()
        );
    }

    private String rackFrontImageUrl(String imageUrl) {
        if (!StringUtils.hasText(imageUrl) || imageUrl.contains(RACK_FRONT_SUFFIX)) {
            return imageUrl;
        }
        if (imageUrl.startsWith("/device-panels/")) {
            return imageUrl;
        }
        if (imageUrl.startsWith("/uploads/device-panels/")) {
            String fileName = imageUrl.substring("/uploads/device-panels/".length());
            return "/uploads/device-panels/" + rackFrontFileName(fileName);
        }
        return imageUrl;
    }

    private String rackFrontFileName(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot <= 0) {
            return fileName + RACK_FRONT_SUFFIX + ".png";
        }
        return fileName.substring(0, dot) + RACK_FRONT_SUFFIX + ".png";
    }

    @PostMapping(value = "/{id}/ports/detect", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    public Map<String, Object> detectPanelPorts(
        @PathVariable Long id,
        @RequestParam(defaultValue = "true") boolean save,
        @RequestParam("file") MultipartFile file
    ) throws IOException {
        BufferedImage source = ImageIO.read(file.getInputStream());
        if (source == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备样张必须是图片文件");
        }
        return detectPanelPorts(id, save, source);
    }

    @PostMapping(value = "/{id}/ports/detect", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    public Map<String, Object> detectStoredPanelPorts(
        @PathVariable Long id,
        @RequestParam(defaultValue = "true") boolean save,
        @RequestBody Map<String, Object> payload
    ) throws IOException {
        String imageUrl = required(string(payload.get("imageUrl")), "设备样张路径不能为空");
        String prefix = "/uploads/device-panels/";
        BufferedImage source;
        if (imageUrl.startsWith(prefix)) {
            source = readUploadedPanelImage(imageUrl, prefix);
        } else {
            source = readInlinePanelImage(payload);
        }
        return detectPanelPorts(id, save, source);
    }

    private BufferedImage readUploadedPanelImage(String imageUrl, String prefix) throws IOException {
        String fileName = imageUrl.substring(prefix.length());
        Path directory = Path.of(storageProperties.getLocalPath(), "device-panels").toAbsolutePath().normalize();
        Path sourcePath = directory.resolve(fileName).normalize();
        if (!StringUtils.hasText(fileName) || !sourcePath.startsWith(directory) || !Files.isRegularFile(sourcePath)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设备样张文件不存在，请重新上传后再识别");
        }
        BufferedImage source = ImageIO.read(sourcePath.toFile());
        if (source == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备样张必须是图片文件");
        }
        return source;
    }

    private BufferedImage readInlinePanelImage(Map<String, Object> payload) throws IOException {
        String imageData = required(string(payload.get("imageData")), "内置设备样张数据不能为空");
        int separator = imageData.indexOf(',');
        if (separator <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备样张数据格式无效");
        }
        String metadata = imageData.substring(0, separator).toLowerCase(Locale.ROOT);
        boolean png = metadata.equals("data:image/png;base64");
        boolean jpeg = metadata.equals("data:image/jpeg;base64") || metadata.equals("data:image/jpg;base64");
        if (!(png || jpeg)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备样张仅支持 PNG、JPG 或 JPEG");
        }
        String encoded = imageData.substring(separator + 1);
        long maxImageBytes = Math.max(1L, Math.min(storageProperties.getMaxFileSizeBytes(), Integer.MAX_VALUE));
        long maxEncodedLength = ((maxImageBytes + 2L) / 3L) * 4L + 4L;
        if (encoded.length() > maxEncodedLength) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备样张超过系统大小限制");
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备样张数据格式无效");
        }
        if (bytes.length == 0 || bytes.length > maxImageBytes) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备样张超过系统大小限制");
        }
        if ((png && !hasPngSignature(bytes)) || (jpeg && !hasJpegSignature(bytes))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备样张内容与图片格式不一致");
        }
        BufferedImage source = ImageIO.read(new ByteArrayInputStream(bytes));
        if (source == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备样张必须是图片文件");
        }
        return source;
    }

    private boolean hasPngSignature(byte[] bytes) {
        return bytes.length >= 8
            && (bytes[0] & 0xff) == 0x89
            && bytes[1] == 0x50
            && bytes[2] == 0x4e
            && bytes[3] == 0x47
            && bytes[4] == 0x0d
            && bytes[5] == 0x0a
            && bytes[6] == 0x1a
            && bytes[7] == 0x0a;
    }

    private boolean hasJpegSignature(byte[] bytes) {
        return bytes.length >= 3
            && (bytes[0] & 0xff) == 0xff
            && (bytes[1] & 0xff) == 0xd8
            && (bytes[2] & 0xff) == 0xff;
    }

    private Map<String, Object> detectPanelPorts(Long id, boolean save, BufferedImage source) {
        assertPortConfigurationSupported(id);
        Rj45PortDetector.DetectionResult result = rj45PortDetector.detect(source);
        List<Rj45PortDetector.DetectedPort> detections = result.ports();
        validateDetections(detections, source.getWidth(), source.getHeight());
        if (save) {
            saveDetectedPorts(id, detections, source.getWidth(), source.getHeight());
        }
        return Map.of(
            "modelId", id,
            "saved", save,
            "detected", detections.size(),
            "imageWidth", source.getWidth(),
            "imageHeight", source.getHeight(),
            "calibrated", result.calibrated(),
            "ports", detections.stream().map(this::detectedPortMap).toList()
        );
    }

    @PostMapping("/{id}/generate-ports")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    public Map<String, Object> generatePorts(
        @PathVariable Long id,
        @RequestParam(defaultValue = "24") int count,
        @RequestParam(required = false) String layout
    ) {
        assertPortConfigurationSupported(id);
        Map<String, Object> model = jdbcTemplate.queryForMap("select * from device_models where id = ?", id);
        String resolvedLayout = devicePanelTemplateService.resolveLayout(
            layout,
            String.valueOf(model.getOrDefault("device_category", "")),
            String.valueOf(model.getOrDefault("model_code", ""))
        );
        var ports = devicePanelTemplateService.generate(resolvedLayout, count);
        validateLegacyPanelPorts(string(model.get("device_category")), ports.stream().map(port -> port.portType()).toList());
        double originalWidth = toDouble(model.get("standard_width"), PANEL_IMAGE_WIDTH);
        double originalHeight = toDouble(model.get("standard_height"), PANEL_IMAGE_HEIGHT);
        jdbcTemplate.update("delete from device_model_ports where model_id = ?", id);
        for (var port : ports) {
            PortGeometry geometry = geometryFromPercent(port.xPercent(), port.yPercent(), port.widthPercent(), port.heightPercent(), originalWidth, originalHeight);
            jdbcTemplate.update(
                """
                    insert into device_model_ports(
                        model_id, port_name, port_type, port_order, x_percent, y_percent, row_no, col_no,
                        width_percent, height_percent, original_width, original_height, x_px, y_px, width_px, height_px,
                        x_ratio, y_ratio, width_ratio, height_ratio,
                        indicator_x_percent, indicator_y_percent, indicator_size_percent, visual_role
                    )
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PORT')
                    """,
                id,
                port.portName(),
                port.portType(),
                port.portOrder(),
                geometry.centerXPercent(),
                geometry.centerYPercent(),
                port.rowNo(),
                port.colNo(),
                geometry.widthPercent(),
                geometry.heightPercent(),
                geometry.originalWidth(),
                geometry.originalHeight(),
                geometry.x(),
                geometry.y(),
                geometry.width(),
                geometry.height(),
                geometry.xRatio(),
                geometry.yRatio(),
                geometry.widthRatio(),
                geometry.heightRatio(),
                port.indicatorXPercent(),
                port.indicatorYPercent(),
                port.indicatorSizePercent()
            );
        }
        jdbcTemplate.update("update device_models set port_count = ?, panel_layout = ?, updated_at = now() where id = ?", ports.size(), resolvedLayout, id);
        devicePortProvisioningService.provisionPortsForModel(id);
        return Map.of("generated", ports.size(), "modelId", id, "layout", resolvedLayout);
    }

    @PostMapping("/{modelId}/apply-to-device/{deviceId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    public Map<String, Object> applyToDevice(@PathVariable Long modelId, @PathVariable Long deviceId) {
        String modelCategory = assertPortConfigurationSupported(modelId);
        com.smartpatch.panel.model.entity.Device targetDevice = deviceMapper.selectById(deviceId);
        if (targetDevice != null && "CABLE_MANAGER".equals(targetDevice.getDeviceType())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请在设备管理中维护理线架型号");
        }
        if (targetDevice != null && modelCategory != null && !modelCategory.equals(targetDevice.getDeviceType())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备型号的分类必须与资产一致");
        }
        jdbcTemplate.update(
            """
                update devices
                set model_id = ?,
                    u_height = (select u_height from device_models where id = ?),
                    updated_at = now()
                where id = ?
                """,
            modelId,
            modelId,
            deviceId
        );
        devicePortProvisioningService.provisionMissingPorts(deviceMapper.selectById(deviceId));
        return jdbcTemplate.queryForMap("select * from devices where id = ?", deviceId);
    }

    @PutMapping("/{id}/ports")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    public Map<String, Object> replacePorts(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        String category = assertPortConfigurationSupported(id);
        @SuppressWarnings("unchecked")
        var ports = (java.util.List<Map<String, Object>>) payload.getOrDefault("ports", java.util.List.of());
        validateLegacyPanelPorts(category, ports.stream().map(p -> string(p.getOrDefault("port_type", "RJ45"))).toList());
        List<Long> existingPortIds = jdbcTemplate.queryForList(
            "select id from device_model_ports where model_id = ?",
            Long.class,
            id
        );
        Set<Long> retainedPortIds = new HashSet<>();
        for (Map<String, Object> port : ports) {
            Long portId = nullableLong(port.get("id"));
            if (portId != null && existingPortIds.contains(portId)) {
                retainedPortIds.add(portId);
            }
        }
        for (Long existingPortId : existingPortIds) {
            if (!retainedPortIds.contains(existingPortId)) {
                jdbcTemplate.update("delete from device_model_ports where id = ? and model_id = ?", existingPortId, id);
            }
        }
        int order = 1;
        for (Map<String, Object> port : ports) {
            PortGeometry geometry = geometryFromPayload(port);
            String portName = String.valueOf(port.getOrDefault("port_name", "P" + order));
            String portType = String.valueOf(port.getOrDefault("port_type", "RJ45"));
            int portOrder = toInt(port.get("port_order"), order);
            int rowNo = toInt(port.get("row_no"), 1);
            int colNo = toInt(port.get("col_no"), order);
            Double indicatorX = toNullablePercent(port, "indicator_center_x", "indicator_x_percent", geometry.originalWidth());
            Double indicatorY = toNullablePercent(port, "indicator_center_y", "indicator_y_percent", geometry.originalHeight());
            Double indicatorSize = toNullableDouble(port.get("indicator_size_percent"));
            Long portId = nullableLong(port.get("id"));
            if (portId != null && retainedPortIds.contains(portId)) {
                jdbcTemplate.update(
                    """
                        update device_model_ports
                        set port_name = ?, port_type = ?, port_order = ?, x_percent = ?, y_percent = ?, row_no = ?, col_no = ?,
                            width_percent = ?, height_percent = ?, original_width = ?, original_height = ?,
                            x_px = ?, y_px = ?, width_px = ?, height_px = ?,
                            x_ratio = ?, y_ratio = ?, width_ratio = ?, height_ratio = ?,
                            indicator_x_percent = ?, indicator_y_percent = ?, indicator_size_percent = ?,
                            visual_role = 'PORT', status = 'TEMPLATE', updated_at = now()
                        where id = ? and model_id = ?
                        """,
                    portName, portType, portOrder, geometry.centerXPercent(), geometry.centerYPercent(), rowNo, colNo,
                    geometry.widthPercent(), geometry.heightPercent(), geometry.originalWidth(), geometry.originalHeight(),
                    geometry.x(), geometry.y(), geometry.width(), geometry.height(),
                    geometry.xRatio(), geometry.yRatio(), geometry.widthRatio(), geometry.heightRatio(),
                    indicatorX, indicatorY, indicatorSize, portId, id
                );
            } else {
                jdbcTemplate.update(
                    """
                        insert into device_model_ports(
                            model_id, port_name, port_type, port_order, x_percent, y_percent, row_no, col_no,
                            width_percent, height_percent, original_width, original_height, x_px, y_px, width_px, height_px,
                            x_ratio, y_ratio, width_ratio, height_ratio,
                            indicator_x_percent, indicator_y_percent, indicator_size_percent, visual_role, status
                        )
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PORT', 'TEMPLATE')
                        """,
                    id, portName, portType, portOrder, geometry.centerXPercent(), geometry.centerYPercent(), rowNo, colNo,
                    geometry.widthPercent(), geometry.heightPercent(), geometry.originalWidth(), geometry.originalHeight(),
                    geometry.x(), geometry.y(), geometry.width(), geometry.height(),
                    geometry.xRatio(), geometry.yRatio(), geometry.widthRatio(), geometry.heightRatio(),
                    indicatorX, indicatorY, indicatorSize
                );
            }
            order++;
        }
        int standardWidth = ports.isEmpty() ? (int) PANEL_IMAGE_WIDTH : originalWidth(ports.get(0));
        int standardHeight = ports.isEmpty() ? (int) PANEL_IMAGE_HEIGHT : originalHeight(ports.get(0));
        jdbcTemplate.update(
            "update device_models set port_count = ?, standard_width = ?, standard_height = ?, updated_at = now() where id = ?",
            ports.size(),
            standardWidth,
            standardHeight,
            id
        );
        devicePortProvisioningService.provisionPortsForModel(id);
        return visualEditor(id);
    }

    @PostMapping("/{id}/ports/detected")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    @Transactional
    public Map<String, Object> importDetectedPorts(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        String category = assertPortConfigurationSupported(id);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> detections = (List<Map<String, Object>>) payload.getOrDefault("ports", List.of());
        validateLegacyPanelPorts(category, detections.stream().map(p -> string(p.getOrDefault("type", "RJ45"))).toList());
        if (detections.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "识别结果不能为空");
        }
        jdbcTemplate.update("delete from device_model_ports where model_id = ?", id);
        int order = 1;
        for (Map<String, Object> detection : detections) {
            String role = string(detection.get("role"));
            String portName = "aux".equalsIgnoreCase(role)
                ? "AUX" + order
                : String.valueOf(detection.getOrDefault("port", order));
            double width = toDouble(detection.get("width"), 52.0);
            double height = toDouble(detection.get("height"), 48.0);
            double centerX = toDouble(detection.get("center_x"), toDouble(detection.get("x"), 0.0) + width / 2);
            double centerY = toDouble(detection.get("center_y"), toDouble(detection.get("y"), 0.0) + height / 2);
            double originalWidth = toDouble(detection.get("originalWidth"), toDouble(detection.get("image_width"), PANEL_IMAGE_WIDTH));
            double originalHeight = toDouble(detection.get("originalHeight"), toDouble(detection.get("image_height"), PANEL_IMAGE_HEIGHT));
            PortGeometry geometry = geometryFromStartAndSize(
                toDouble(detection.get("x"), centerX - width / 2),
                toDouble(detection.get("y"), centerY - height / 2),
                width,
                height,
                originalWidth,
                originalHeight
            );
            jdbcTemplate.update(
                """
                    insert into device_model_ports(
                        model_id, port_name, port_type, port_order, x_percent, y_percent, row_no, col_no,
                        width_percent, height_percent, original_width, original_height, x_px, y_px, width_px, height_px,
                        x_ratio, y_ratio, width_ratio, height_ratio, visual_role, status
                    )
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PORT', 'TEMPLATE')
                    """,
                id,
                portName,
                String.valueOf(detection.getOrDefault("type", "RJ45")),
                order,
                geometry.centerXPercent(),
                geometry.centerYPercent(),
                toInt(detection.get("row"), 1),
                order,
                geometry.widthPercent(),
                geometry.heightPercent(),
                geometry.originalWidth(),
                geometry.originalHeight(),
                geometry.x(),
                geometry.y(),
                geometry.width(),
                geometry.height(),
                geometry.xRatio(),
                geometry.yRatio(),
                geometry.widthRatio(),
                geometry.heightRatio()
            );
            order++;
        }
        int standardWidth = detections.isEmpty() ? (int) PANEL_IMAGE_WIDTH : originalWidth(detections.get(0));
        int standardHeight = detections.isEmpty() ? (int) PANEL_IMAGE_HEIGHT : originalHeight(detections.get(0));
        jdbcTemplate.update(
            "update device_models set port_count = ?, standard_width = ?, standard_height = ?, updated_at = now() where id = ?",
            detections.size(),
            standardWidth,
            standardHeight,
            id
        );
        devicePortProvisioningService.provisionPortsForModel(id);
        return visualEditor(id);
    }

    private void saveDetectedPorts(Long id, List<Rj45PortDetector.DetectedPort> detections, int originalWidth, int originalHeight) {
        jdbcTemplate.update("delete from device_model_ports where model_id = ?", id);
        int order = 1;
        for (Rj45PortDetector.DetectedPort detection : detections) {
            PortGeometry geometry = geometryFromStartAndSize(
                detection.x(),
                detection.y(),
                detection.width(),
                detection.height(),
                originalWidth,
                originalHeight
            );
            jdbcTemplate.update(
                """
                    insert into device_model_ports(
                        model_id, port_name, port_type, port_order, x_percent, y_percent, row_no, col_no,
                        width_percent, height_percent, original_width, original_height, x_px, y_px, width_px, height_px,
                        x_ratio, y_ratio, width_ratio, height_ratio, visual_role, status
                    )
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PORT', 'TEMPLATE')
                    """,
                id,
                detection.port(),
                detection.type(),
                order,
                geometry.centerXPercent(),
                geometry.centerYPercent(),
                detection.row(),
                order,
                geometry.widthPercent(),
                geometry.heightPercent(),
                geometry.originalWidth(),
                geometry.originalHeight(),
                geometry.x(),
                geometry.y(),
                geometry.width(),
                geometry.height(),
                geometry.xRatio(),
                geometry.yRatio(),
                geometry.widthRatio(),
                geometry.heightRatio()
            );
            order++;
        }
        jdbcTemplate.update("update device_models set port_count = ?, updated_at = now() where id = ?", detections.size(), id);
        jdbcTemplate.update("update device_models set standard_width = ?, standard_height = ?, updated_at = now() where id = ?", originalWidth, originalHeight, id);
        devicePortProvisioningService.provisionPortsForModel(id);
    }

    private void validateDetections(List<Rj45PortDetector.DetectedPort> detections, int originalWidth, int originalHeight) {
        if (detections.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "未识别到端口，请确认样张清晰且为设备正面图");
        }
        double maxPortWidth = Math.max(20.0, 180.0 * Math.max(1, originalWidth) / PANEL_IMAGE_WIDTH);
        double maxPortHeight = Math.max(20.0, 220.0 * Math.max(1, originalHeight) / PANEL_IMAGE_HEIGHT);
        boolean invalid = detections.stream().anyMatch(detection ->
            detection.x() < 0
                || detection.y() < 0
                || detection.width() <= 0
                || detection.height() <= 0
                || detection.x() + detection.width() > originalWidth
                || detection.y() + detection.height() > originalHeight
                || detection.width() > maxPortWidth
                || detection.height() > maxPortHeight
        );
        if (invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "端口识别结果异常，请使用清晰的设备正面样张重新识别");
        }
    }

    private Map<String, Object> detectedPortMap(Rj45PortDetector.DetectedPort detection) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("port", detection.port());
        result.put("x", detection.x());
        result.put("y", detection.y());
        result.put("width", detection.width());
        result.put("height", detection.height());
        result.put("center_x", detection.centerX());
        result.put("center_y", detection.centerY());
        result.put("row", detection.row());
        result.put("role", detection.role());
        result.put("type", detection.type());
        result.put("score", detection.score());
        return result;
    }

    private Map<String, Object> withOriginalCoordinates(Map<String, Object> row) {
        Map<String, Object> result = new LinkedHashMap<>(row);
        int originalWidth = toInt(row.get("original_width"), (int) PANEL_IMAGE_WIDTH);
        int originalHeight = toInt(row.get("original_height"), (int) PANEL_IMAGE_HEIGHT);
        Double storedXRatio = toNullableDouble(row.get("x_ratio"));
        Double storedYRatio = toNullableDouble(row.get("y_ratio"));
        Double storedWidthRatio = toNullableDouble(row.get("width_ratio"));
        Double storedHeightRatio = toNullableDouble(row.get("height_ratio"));
        double width = storedWidthRatio == null
            ? toDouble(row.get("width_px"), percentToPixel(row.get("width_percent"), 2.4, originalWidth))
            : storedWidthRatio * originalWidth;
        double height = storedHeightRatio == null
            ? toDouble(row.get("height_px"), percentToPixel(row.get("height_percent"), 18.0, originalHeight))
            : storedHeightRatio * originalHeight;
        double x = storedXRatio == null
            ? toDouble(row.get("x_px"), percentToPixel(row.get("x_percent"), 50.0, originalWidth) - width / 2.0)
            : storedXRatio * originalWidth;
        double y = storedYRatio == null
            ? toDouble(row.get("y_px"), percentToPixel(row.get("y_percent"), 50.0, originalHeight) - height / 2.0)
            : storedYRatio * originalHeight;
        double centerX = x + width / 2.0;
        double centerY = y + height / 2.0;
        result.put("image_width", originalWidth);
        result.put("image_height", originalHeight);
        result.put("originalWidth", originalWidth);
        result.put("originalHeight", originalHeight);
        result.put("center_x", decimal(centerX));
        result.put("center_y", decimal(centerY));
        result.put("width", decimal(width));
        result.put("height", decimal(height));
        result.put("x", decimal(x));
        result.put("y", decimal(y));
        result.put("xRatio", ratioDecimal(storedXRatio == null ? x / originalWidth : storedXRatio));
        result.put("yRatio", ratioDecimal(storedYRatio == null ? y / originalHeight : storedYRatio));
        result.put("widthRatio", ratioDecimal(storedWidthRatio == null ? width / originalWidth : storedWidthRatio));
        result.put("heightRatio", ratioDecimal(storedHeightRatio == null ? height / originalHeight : storedHeightRatio));
        if (row.get("indicator_x_percent") != null) {
            result.put("indicator_center_x", decimal(percentToPixel(row.get("indicator_x_percent"), 0.0, originalWidth)));
        }
        if (row.get("indicator_y_percent") != null) {
            result.put("indicator_center_y", decimal(percentToPixel(row.get("indicator_y_percent"), 0.0, originalHeight)));
        }
        removePercentFields(result);
        return result;
    }

    private PortGeometry geometryFromPayload(Map<String, Object> row) {
        double originalWidth = toDouble(row.get("originalWidth"), toDouble(row.get("original_width"), PANEL_IMAGE_WIDTH));
        double originalHeight = toDouble(row.get("originalHeight"), toDouble(row.get("original_height"), PANEL_IMAGE_HEIGHT));
        double width = row.get("widthRatio") != null
            ? toDouble(row.get("widthRatio"), 0.0) * originalWidth
            : toDouble(row.get("width"), percentToPixel(row.get("width_percent"), 2.4, originalWidth));
        double height = row.get("heightRatio") != null
            ? toDouble(row.get("heightRatio"), 0.0) * originalHeight
            : toDouble(row.get("height"), percentToPixel(row.get("height_percent"), 18.0, originalHeight));
        double x;
        if (row.get("xRatio") != null) {
            x = toDouble(row.get("xRatio"), 0.0) * originalWidth;
        } else if (row.get("x") != null) {
            x = toDouble(row.get("x"), 0.0);
        } else if (row.get("center_x") != null) {
            x = toDouble(row.get("center_x"), originalWidth / 2.0) - width / 2.0;
        } else {
            x = percentToPixel(row.get("x_percent"), 50.0, originalWidth) - width / 2.0;
        }
        double y;
        if (row.get("yRatio") != null) {
            y = toDouble(row.get("yRatio"), 0.0) * originalHeight;
        } else if (row.get("y") != null) {
            y = toDouble(row.get("y"), 0.0);
        } else if (row.get("center_y") != null) {
            y = toDouble(row.get("center_y"), originalHeight / 2.0) - height / 2.0;
        } else {
            y = percentToPixel(row.get("y_percent"), 50.0, originalHeight) - height / 2.0;
        }
        return geometryFromStartAndSize(x, y, width, height, originalWidth, originalHeight);
    }

    private int originalWidth(Map<String, Object> row) {
        return Math.max(1, (int) Math.round(toDouble(row.get("originalWidth"), toDouble(row.get("original_width"), PANEL_IMAGE_WIDTH))));
    }

    private int originalHeight(Map<String, Object> row) {
        return Math.max(1, (int) Math.round(toDouble(row.get("originalHeight"), toDouble(row.get("original_height"), PANEL_IMAGE_HEIGHT))));
    }

    private PortGeometry geometryFromPercent(double centerXPercent, double centerYPercent, double widthPercent, double heightPercent, double originalWidth, double originalHeight) {
        double width = percentToPixel(widthPercent, 2.4, originalWidth);
        double height = percentToPixel(heightPercent, 18.0, originalHeight);
        double x = percentToPixel(centerXPercent, 50.0, originalWidth) - width / 2.0;
        double y = percentToPixel(centerYPercent, 50.0, originalHeight) - height / 2.0;
        return geometryFromStartAndSize(x, y, width, height, originalWidth, originalHeight);
    }

    private void removePercentFields(Map<String, Object> row) {
        row.remove("x_percent");
        row.remove("y_percent");
        row.remove("width_percent");
        row.remove("height_percent");
        row.remove("indicator_x_percent");
        row.remove("indicator_y_percent");
        row.remove("indicator_size_percent");
    }

    private PortGeometry geometryFromStartAndSize(double x, double y, double width, double height, double originalWidth, double originalHeight) {
        double safeWidth = Math.max(1.0, width);
        double safeHeight = Math.max(1.0, height);
        double safeOriginalWidth = Math.max(1.0, originalWidth);
        double safeOriginalHeight = Math.max(1.0, originalHeight);
        double safeX = Math.max(0.0, Math.min(safeOriginalWidth - safeWidth, x));
        double safeY = Math.max(0.0, Math.min(safeOriginalHeight - safeHeight, y));
        return new PortGeometry(
            (int) Math.round(safeOriginalWidth),
            (int) Math.round(safeOriginalHeight),
            decimal(safeX),
            decimal(safeY),
            decimal(safeWidth),
            decimal(safeHeight),
            percent(safeX + safeWidth / 2.0, safeOriginalWidth),
            percent(safeY + safeHeight / 2.0, safeOriginalHeight),
            percent(safeWidth, safeOriginalWidth),
            percent(safeHeight, safeOriginalHeight),
            ratioDecimal(safeX / safeOriginalWidth),
            ratioDecimal(safeY / safeOriginalHeight),
            ratioDecimal(safeWidth / safeOriginalWidth),
            ratioDecimal(safeHeight / safeOriginalHeight)
        );
    }

    private double percentToPixel(Object value, double fallbackPercent, double fullSize) {
        return toDouble(value, fallbackPercent) * fullSize / 100.0;
    }

    private double toPercent(Map<String, Object> row, String centerKey, String startKey, String sizeKey, String percentKey, double fullSize, double fallback) {
        if (row.get(centerKey) != null) {
            return percent(toDouble(row.get(centerKey), fullSize * fallback / 100.0), fullSize);
        }
        if (row.get(startKey) != null) {
            return percent(toDouble(row.get(startKey), 0.0) + toDouble(row.get(sizeKey), 0.0) / 2.0, fullSize);
        }
        return toDouble(row.get(percentKey), fallback);
    }

    private double toSizePercent(Map<String, Object> row, String sizeKey, String percentKey, double fullSize, double fallback) {
        return row.get(sizeKey) == null ? toDouble(row.get(percentKey), fallback) : percent(toDouble(row.get(sizeKey), fullSize * fallback / 100.0), fullSize);
    }

    private Double toNullablePercent(Map<String, Object> row, String originalKey, String percentKey, double fullSize) {
        if (row.get(originalKey) != null) {
            return percent(toDouble(row.get(originalKey), 0.0), fullSize);
        }
        return toNullableDouble(row.get(percentKey));
    }

    private double decimal(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private double ratioDecimal(double value) {
        return Math.round(Math.max(0.0, Math.min(1.0, value)) * 100000000.0) / 100000000.0;
    }

    private int toInt(Object value, int fallback) {
        if (value == null || String.valueOf(value).isBlank()) {
            return fallback;
        }
        return value instanceof Number number ? number.intValue() : Integer.parseInt(String.valueOf(value));
    }

    private double toDouble(Object value, double fallback) {
        if (value == null || String.valueOf(value).isBlank()) {
            return fallback;
        }
        return value instanceof Number number ? number.doubleValue() : Double.parseDouble(String.valueOf(value));
    }

    private Double toNullableDouble(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        return value instanceof Number number ? number.doubleValue() : Double.parseDouble(String.valueOf(value));
    }

    private Map<String, Object> validateTemplatePayload(Map<String, Object> payload, boolean systemDefault) {
        String modelCode = required(string(payload.get("model_code")), "型号ID不能为空");
        String deviceCategory = normalizeType(string(payload.get("device_category")));
        String panelImageUrl = required(string(payload.get("panel_image_url")), "设备样张不能为空");
        Object brandId = payload.get("brand_id");
        if (brandId == null || String.valueOf(brandId).isBlank()) {
            brandId = resolveBrandId(string(payload.get("vendor")));
        }
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("brand_id", brandId);
        values.put("model_code", systemDefault ? modelCode : modelCode.trim());
        values.put("device_category", deviceCategory);
        values.put("panel_image_url", panelImageUrl);
        values.put("port_count", toInt(payload.get("port_count"), defaultPortCount(deviceCategory)));
        int uHeight = toInt(payload.get("u_height"), 1);
        if (!DevicePanelImage.STANDARD_U_HEIGHTS.contains(uHeight)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前系统支持 1U、2U 或 4U 设备");
        }
        values.put("u_height", uHeight);
        values.put("panel_layout", StringUtils.hasText(string(payload.get("panel_layout"))) ? string(payload.get("panel_layout")).trim() : defaultLayout(deviceCategory));
        values.put("standard_width", RACK_FRONT_WIDTH);
        values.put("standard_height", RACK_FRONT_HEIGHT * uHeight);
        values.put("remark", string(payload.get("remark")));
        return values;
    }

    private Long resolveBrandId(String vendor) {
        if (!StringUtils.hasText(vendor)) {
            return null;
        }
        String name = vendor.trim();
        List<Long> existing = jdbcTemplate.queryForList("select id from device_brands where lower(name) = lower(?) order by id limit 1", Long.class, name);
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        String code = "BRAND-AUTO-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        jdbcTemplate.update("insert into device_brands(code, name, remark) values (?, ?, '设备模板自动创建')", code, name);
        return jdbcTemplate.queryForObject("select id from device_brands where name = ? order by id desc limit 1", Long.class, name);
    }

    private double percent(double value, double denominator) {
        return Math.round(value * 10000.0 / denominator) / 100.0;
    }

    private void assertLegacyTemplateSupported(Map<String, Object> values) {
        if (values.get("panel_medium") != null || values.containsKey("supports_rfid")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请通过设备型号管理配置配线架属性");
        }
        if ("CABLE_MANAGER".equalsIgnoreCase(String.valueOf(values.get("device_category")).trim())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请通过设备型号管理完成理线架样张配置");
        }
    }

    private boolean isPanel(String category) {
        return "ELECTRONIC_PATCH_PANEL".equals(category) || "PASSIVE_PATCH_PANEL".equals(category);
    }

    private void validateLegacyPanelPorts(String category, List<String> types) {
        if (isPanel(category) && !devicePortProvisioningService.compatiblePanelInterfaces("COPPER").containsAll(types)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "铜缆配线架请选择铜缆接口");
        }
    }

    private String assertPortConfigurationSupported(Long modelId) {
        if (jdbcTemplate.queryForList("select panel_medium from device_models where id = ? for share",
            String.class, modelId).contains("FIBER")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "光纤配线架仅支持在型号管理中手工配置端口，暂不能应用到设备");
        }
        List<String> categories = jdbcTemplate.queryForList(
            "select device_category from device_models where id = ?", String.class, modelId);
        if (categories.contains("CABLE_MANAGER")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "理线架不支持端口识别或端口配置");
        }
        String category = categories.stream().findFirst().orElse(null);
        if (category != null && Boolean.FALSE.equals(jdbcTemplate.queryForObject(
            "select supports_ports from device_types where code = ?", Boolean.class, category))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "该设备类型不支持端口配置");
        }
        return category;
    }

    private String normalizeType(String value) {
        String raw = required(value, "设备类型不能为空").trim();
        if ("配线架".equals(raw) || "PATCH".equalsIgnoreCase(raw) || "PANEL".equalsIgnoreCase(raw)) {
            return "ELECTRONIC_PATCH_PANEL";
        }
        if ("交换机".equals(raw)) {
            return "SWITCH";
        }
        return raw.toUpperCase(Locale.ROOT);
    }

    private String defaultLayout(String deviceCategory) {
        return switch (deviceCategory) {
            case "DTU" -> "DTU_RACK_1U";
            case "SWITCH" -> "SWITCH_24_4";
            case "ELECTRONIC_PATCH_PANEL" -> "ELECTRONIC_PATCH_24";
            default -> "GENERIC";
        };
    }

    private int defaultPortCount(String deviceCategory) {
        return switch (deviceCategory) {
            case "DTU" -> 4;
            case "SWITCH" -> 28;
            case "ELECTRONIC_PATCH_PANEL" -> 24;
            default -> 24;
        };
    }

    private String required(String value, String message) {
        if (!StringUtils.hasText(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
        return value.trim();
    }

    private String string(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private Long nullableLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (!StringUtils.hasText(string(value))) {
            return null;
        }
        try {
            return Long.parseLong(string(value).trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
