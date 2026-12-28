package com.smartpatch.panel.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.config.StorageProperties;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class CadRecognitionData {
    private static final Set<String> LAYERS = Set.of("WALL", "DOOR", "WINDOW", "COLUMN", "ROOM_LABEL", "DATA_POINT",
        "VOICE_POINT", "AP", "CAMERA", "ACCESS_CONTROL", "CABINET", "CABLE_TRAY", "CONDUIT", "ANNOTATION",
        "LEGEND", "DIMENSION", "IGNORE", "UNKNOWN", "AXIS");
    private static final Set<String> SYMBOLS = Set.of("INFORMATION_POINT", "CAMERA", "ACCESS_DEVICE", "ACCESS_POINT",
        "CABINET", "WALL_CABINET", "WEAK_CURRENT_BOX", "SWITCH", "PATCH_PANEL", "DTU", "UPS", "JUNCTION", "RISER");
    private static final Set<String> SERVICES = Set.of("DATA", "VOICE", "AP", "SURVEILLANCE", "ACCESS_CONTROL", "PRINTER", "OTHER");
    static final Map<String, String> CANDIDATE_TABLES = Map.of(
        "CABINET", "cad_cabinet_candidates", "DEVICE", "cad_device_candidates",
        "ROUTE", "cad_route_candidates", "TOPOLOGY", "cad_topology_candidates"
    );
    static final long RESULT_LIMIT = 32 * 1024L * 1024L;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final StorageProperties storage;

    String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("无法保存 CAD 识别数据", error);
        }
    }

    Map<String, Object> object(String json) {
        try {
            return mapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("CAD 数据格式不合法", error);
        }
    }

    Map<String, Object> readResult(Path file) throws IOException {
        return mapper.readValue(file.toFile(), new TypeReference<>() {});
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> rows(Object value) {
        if (!(value instanceof List<?> items) || !items.stream().allMatch(Map.class::isInstance)) {
            return List.of();
        }
        return (List<Map<String, Object>>) items;
    }

    static String text(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    static String bounded(Object value, int limit) {
        String text = text(value);
        return text.length() > limit ? text.substring(0, limit) : text;
    }

    static Long id(Object value) {
        if (value instanceof Number n && n.doubleValue() == n.longValue() && n.longValue() > 0) {
            return n.longValue();
        }
        return null;
    }

    static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    Path runDirectory(long job, String token) throws IOException {
        Path root = Path.of(storage.getLocalPath()).toRealPath();
        Path directory = root.resolve(".cad-runs").resolve(Long.toString(job)).resolve(UUID.fromString(token).toString());
        Files.createDirectories(directory);
        if (!directory.toRealPath().equals(directory)) {
            throw new IOException("CAD 执行目录包含外部路径");
        }
        return directory;
    }

    // Converter SVGs contain a transparent page rect even when no geometry was
    // drawn. Only paths outside definitions count. Never resolve external XML.
    String previewIssue(String url) {
        if (!url.startsWith("/uploads/") || !url.endsWith(".svg")) return "缺少有效的 CAD 底图";
        try {
            Path root = Path.of(storage.getLocalPath()).toRealPath();
            Path path = root.resolve(url.substring("/uploads/".length())).normalize();
            if (!path.startsWith(root) || !path.equals(path.toRealPath()) || !Files.isRegularFile(path)
                || Files.size(path) > RESULT_LIMIT) return "底图文件无效或过大";
            var factory = javax.xml.stream.XMLInputFactory.newFactory();
            factory.setProperty(javax.xml.stream.XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty(javax.xml.stream.XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
            try (var input = Files.newInputStream(path)) {
                var xml = factory.createXMLStreamReader(input);
                try {
                    if (xml.nextTag() != javax.xml.stream.XMLStreamConstants.START_ELEMENT
                        || !"svg".equals(xml.getLocalName()) || !"http://www.w3.org/2000/svg".equals(xml.getNamespaceURI())) {
                        return "底图格式异常";
                    }
                    int definitions = 0;
                    boolean drawn = false;
                    while (xml.hasNext()) {
                        xml.next();
                        if (xml.isStartElement()) {
                            if ("defs".equals(xml.getLocalName())) definitions++;
                            if (definitions == 0 && "path".equals(xml.getLocalName())
                                && !text(xml.getAttributeValue(null, "d")).isBlank()) drawn = true;
                        } else if (xml.isEndElement() && "defs".equals(xml.getLocalName())) definitions--;
                    }
                    return drawn ? "" : "底图无绘图内容，请核对图层及图框";
                } finally {
                    xml.close();
                }
            }
        } catch (IOException | javax.xml.stream.XMLStreamException invalid) {
            return "底图文件缺失或无法读取";
        }
    }

    Path resultArtifact(Path directory, Object filename, String pattern) throws IOException {
        String name = text(filename);
        if (!name.matches(pattern)) {
            throw new IOException("CAD 输出文件名不合法");
        }
        Path path = directory.toRealPath().resolve(name);
        if (!path.equals(path.toRealPath()) || !Files.isRegularFile(path) || Files.size(path) > RESULT_LIMIT) {
            throw new IOException("CAD 输出文件无效或超过大小限制");
        }
        return path;
    }

    Map<String, Object> geometryFile(Path directory, Map<String, Object> sheet) throws IOException {
        Path path = resultArtifact(directory, sheet.get("geometryFileName"), "geometry-[0-9]{3}\\.json");
        Map<String, Object> output = readResult(path);
        if (!text(output.get("sheetKey")).equals(sheet.get("key"))) {
            throw new IOException("CAD 图纸与几何文件身份不一致");
        }
        return output;
    }

    CadCoordinateProjection projection(List<Map<String, Object>> sheets) {
        var result = new CadCoordinateProjection();
        Map<String, Long> byKey = new LinkedHashMap<>();
        for (var sheet : sheets) byKey.put(text(sheet.get("sheet_key")), id(sheet.get("id")));
        for (var source : sheets) {
            if (source.get("registration") == null) continue;
            var registration = object(text(source.get("registration")));
            Long target = byKey.get(text(registration.get("targetSheetKey")));
            Long origin = id(source.get("id"));
            if (target == null || origin == null || target.equals(origin)) continue;
            double[][] anchors = rows(registration.get("anchors")).stream().map(row -> new double[]{
                anchorAxis(row.get("sourceX")), anchorAxis(row.get("sourceY")),
                anchorAxis(row.get("targetX")), anchorAxis(row.get("targetY"))
            }).toArray(double[][]::new);
            result.register(origin, target, new CadAffineTransform(anchors, "MANUAL_AFFINE".equals(registration.get("method"))));
        }
        return result;
    }

    private double anchorAxis(Object value) {
        return value instanceof Number number ? number.doubleValue() : Double.NaN;
    }

    public List<Map<String, Object>> symbolSnapshot(long buildingId) {
        return jdbc.query("""
            select id, version, template_name, definition::text, source_kind, building_id
                from cad_symbol_templates where active and (building_id is null or building_id = ?)
                order by building_id nulls last, id desc
            """, (rs, index) -> {
                Map<String, Object> row = object(rs.getString(4));
                row.put("templateId", rs.getLong(1));
                row.put("version", rs.getInt(2));
                row.put("templateName", rs.getString(3));
                row.put("sourceKind", rs.getString(5));
                row.put("buildingId", rs.getObject(6));
                row.put("scope", rs.getObject(6) == null ? "GLOBAL" : "BUILDING");
                return row;
            }, buildingId);
    }

    public List<Map<String, Object>> layerSnapshot(long jobId, long buildingId) {
        Map<String, Map<String, Object>> layers = new LinkedHashMap<>();
        for (var row : listProfiles(buildingId)) {
            for (var layer : rows(row.get("layers"))) {
                layers.put(text(layer.get("layerName")), layer);
            }
        }
        jdbc.queryForList("""
            select layer_name as "layerName", category, visible, selected from cad_import_layers
                where job_id = ? and classification_evidence = 'REVIEWER' order by id
            """, jobId).forEach(layer -> layers.put(text(layer.get("layerName")), layer));
        return new ArrayList<>(layers.values());
    }

    public List<Map<String, Object>> listProfiles(long buildingId) {
        return jdbc.query("""
            select id, building_id, profile_name, version, definition::text
                from cad_layer_profiles where building_id is null or building_id = ? order by building_id nulls first, id
            """, (rs, index) -> {
                var row = object(rs.getString(5));
                row.put("id", rs.getLong(1));
                row.put("buildingId", rs.getObject(2));
                row.put("name", rs.getString(3));
                row.put("version", rs.getInt(4));
                return row;
            }, buildingId);
    }

    @Transactional
    public Map<String, Object> saveProfile(Map<String, Object> input, String operator) {
        Long building = scope(input);
        String name = required(input.get("name"), 128, "请输入图层模板名称");
        List<Map<String, Object>> layers = parseLayers(input.get("layers"));
        if (layers.isEmpty()) {
            throw bad("请填写图层配置");
        }
        Long profileId = id(input.get("id"));
        String settings = json(Map.of("layers", layers));
        if (profileId == null) {
            profileId = jdbc.queryForObject("""
                insert into cad_layer_profiles(building_id, profile_name, definition, updated_by)
                    values (?, ?, ?::jsonb, ?) returning id
                """, Long.class, building, name, settings, operator);
        } else if (jdbc.update("""
            update cad_layer_profiles set profile_name = ?, definition = ?::jsonb, version = version + 1,
                updated_by = ?, updated_at = now() where id = ? and version = ? and building_id is not distinct from ?::bigint
            """, name, settings, operator, profileId, id(input.get("version")), building) != 1) {
            throw conflict("图层模板版本已变化");
        }
        return Map.of("id", profileId);
    }

    List<Map<String, Object>> parseLayers(Object value) {
        List<Map<String, Object>> definitions = rows(value);
        if (definitions.size() > 1000 || !(value instanceof List<?> list) || list.size() != definitions.size()) {
            throw bad("图层配置格式或数量不合法");
        }
        return definitions.stream().map(row -> {
            String name = required(row.get("layerName"), 255, "无效的图层名");
            String category = text(row.get("category"));
            if (!LAYERS.contains(category) || !(row.get("visible") instanceof Boolean) || !(row.get("selected") instanceof Boolean)) {
                throw bad("图层分类或显示、排除选项不合法");
            }
            return Map.<String, Object>of("layerName", name, "category", category, "visible", row.get("visible"), "selected", row.get("selected"));
        }).toList();
    }

    @Transactional
    public Map<String, Object> saveTemplate(Long templateId, Map<String, Object> input, String operator) {
        Long building = scope(input);
        String name = required(input.get("templateName"), 128, "请输入模板名称");
        String category = text(input.get("category"));
        String type = text(input.get("serviceType"));
        Long count = id(input.get("portCount"));
        if (!SYMBOLS.contains(category) || !SERVICES.contains(type) || count == null || count > 16) {
            throw bad("符号类别、信息点类型或端口数不合法");
        }
        Map<String, Object> definition = new LinkedHashMap<>();
        definition.put("category", category);
        definition.put("serviceType", type);
        definition.put("portCount", count);
        definition.put("blockAliases", strings(input.get("blockAliases"), 32));
        definition.put("layerAliases", strings(input.get("layerAliases"), 32));
        Object shape = input.get("geometry");
        validatePaths(shape, false);
        definition.put("geometry", shape == null ? List.of() : shape);
        if (strings(input.get("blockAliases"), 32).isEmpty() && (!(shape instanceof List<?> paths) || paths.isEmpty())) {
            throw bad("模板至少需要 CAD 图块别名或实际符号几何");
        }
        for (String key : List.of("allowRotation", "allowScale", "allowMirror")) {
            definition.put(key, input.get(key) instanceof Boolean flag ? flag : !key.equals("allowMirror"));
        }
        String source = text(input.get("sourceKind"));
        if (!Set.of("LEGEND", "SELECTION", "MANUAL", "HISTORICAL").contains(source)) {
            source = "MANUAL";
        }
        if (templateId == null) {
            templateId = jdbc.queryForObject("""
                insert into cad_symbol_templates(building_id, template_name, source_kind, definition, updated_by)
                    values (?, ?, ?, ?::jsonb, ?) returning id
                """, Long.class, building, name, source, json(definition), operator);
        } else if (jdbc.update("""
            update cad_symbol_templates set template_name = ?, source_kind = ?, definition = ?::jsonb,
                version = version + 1, updated_by = ?, updated_at = now()
                where id = ? and active and version = ? and building_id is not distinct from ?::bigint
            """, name, source, json(definition), operator, templateId, id(input.get("version")), building) != 1) {
            throw conflict("符号模板版本或作用范围已经变化");
        }
        return Map.of("id", templateId);
    }

    @Transactional
    public void deleteTemplate(long id, int version, String operator) {
        if (jdbc.update("""
            update cad_symbol_templates set active = false, version = version + 1,
                updated_by = ?, updated_at = now() where id = ? and version = ? and active
            """, operator, id, version) != 1) {
            throw conflict("符号模板版本已经变化");
        }
    }

    private Long scope(Map<String, Object> input) {
        if (input.get("buildingId") == null) {
            return null;
        }
        Long building = id(input.get("buildingId"));
        if (building == null || !Boolean.TRUE.equals(jdbc.queryForObject(
            "select exists(select 1 from buildings where id = ?)", Boolean.class, building))) {
            throw bad("模板的目标楼栋不存在");
        }
        return building;
    }

    private String required(Object value, int max, String failure) {
        String text = text(value);
        if (!(value instanceof String) || text.isBlank() || text.length() > max) {
            throw bad(failure);
        }
        return text;
    }

    List<String> strings(Object raw, int limit) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > limit) {
            throw bad("CAD 配置列表超过限制");
        }
        return list.stream().map(item -> required(item, 255, "CAD 配置项格式不合法")).distinct().toList();
    }

    void validatePaths(Object value, boolean polygon) {
        if (value == null && !polygon) {
            return;
        }
        if (!(value instanceof List<?> paths) || paths.size() > 32 || polygon && paths.isEmpty()) {
            throw bad("图形路径数量不合法");
        }
        List<List<Line2D.Double>> rings = new ArrayList<>();
        for (Object item : paths) {
            if (!(item instanceof List<?> path) || path.size() > 256 || path.size() < (polygon ? 4 : 2)) {
                throw bad("图形顶点数量不合法");
            }
            for (Object point : path) {
                if (!(point instanceof List<?> coords) || coords.size() != 2 || coords.stream().anyMatch(
                    xy -> !(xy instanceof Number n) || !Double.isFinite(n.doubleValue())
                        || (polygon ? n.doubleValue() < 0 || n.doubleValue() > 100 : Math.abs(n.doubleValue()) > 100_000_000))) {
                    throw bad("CAD 图形坐标无效");
                }
            }
            if (polygon) {
                rings.add(validateRing(path));
            }
        }
        if (!rings.isEmpty()) {
            validateHoles(rings);
        }
    }

    void validateRoomPolygon(Object value) {
        if (!(value instanceof Map<?, ?> geometry) || !"Polygon".equals(geometry.get("type"))) {
            throw bad("房间边界必须是多边形");
        }
        validatePaths(geometry.get("coordinates"), true);
    }

    private List<Line2D.Double> validateRing(List<?> path) {
        double area = 0;
        double[][] points = path.stream().map(value -> {
            List<?> xy = (List<?>) value;
            return new double[] {((Number) xy.get(0)).doubleValue(), ((Number) xy.get(1)).doubleValue()};
        }).toArray(double[][]::new);
        int edges = points.length - 1;
        if (!java.util.Arrays.equals(points[0], points[edges])) {
            throw bad("房间多边形必须闭合");
        }
        List<Line2D.Double> segments = new ArrayList<>(edges);
        for (int i = 0; i < edges; i++) {
            double[] a = points[i], b = points[i + 1];
            double[] next = points[(i + 2) % edges];
            if (a[0] == b[0] && a[1] == b[1]) {
                throw bad("房间多边形包含零长度边");
            }
            double dx = b[0] - a[0], dy = b[1] - a[1];
            double nx = next[0] - b[0], ny = next[1] - b[1];
            if (dx * ny == dy * nx && dx * nx + dy * ny < 0) {
                throw bad("房间多边形存在重叠边");
            }
            segments.add(new Line2D.Double(a[0], a[1], b[0], b[1]));
            area += a[0] * b[1] - b[0] * a[1];
            for (int j = i + 2; j < edges; j++) {
                if ((i != 0 || j != edges - 1) && Line2D.linesIntersect(
                    a[0], a[1], b[0], b[1], points[j][0], points[j][1], points[j+1][0], points[j+1][1])) {
                    throw bad("房间多边形存在自相交");
                }
            }
        }
        if (Math.abs(area) < 0.0001) {
            throw bad("房间多边形面积过小");
        }
        return segments;
    }

    private void validateHoles(List<List<Line2D.Double>> rings) {
        List<Path2D.Double> paths = rings.stream().map(ring -> {
            Path2D.Double path = new Path2D.Double();
            path.moveTo(ring.get(0).x1, ring.get(0).y1);
            ring.forEach(edge -> path.lineTo(edge.x2, edge.y2));
            path.closePath();
            return path;
        }).toList();
        for (int i = 1; i < rings.size(); i++) {
            List<Line2D.Double> hole = rings.get(i);
            Line2D.Double first = hole.get(0);
            if (!paths.get(0).contains(first.x1, first.y1)) {
                throw bad("房间孔洞必须严格位于外环内部");
            }
            for (int j = 0; j < i; j++) {
                List<Line2D.Double> other = rings.get(j);
                if (hole.stream().anyMatch(edge -> other.stream().anyMatch(edge::intersectsLine))) {
                    throw bad("房间外环或孔洞之间不得相交或接触");
                }
                if (j > 0 && (paths.get(j).contains(first.x1, first.y1)
                    || paths.get(i).contains(other.get(0).x1, other.get(0).y1))) {
                    throw bad("房间孔洞不得彼此包含");
                }
            }
        }
    }

    Map<String, Object> validateSelection(long jobId, Map<String, Object> input) {
        String key = required(input.get("sheetKey"), 128, "请选择识别图纸");
        var sheets = jdbc.queryForList("""
            select s.sheet_title, s.layout_name, s.bounds_json::text as bounds,
                exists(select 1 from cad_floor_candidates f where f.job_id = s.job_id and f.primary_sheet_id = s.id) as primary_floor_plan,
                (select f.proposed_floor_no from cad_floor_candidates f where f.job_id = s.job_id
                    and f.detected_label = s.floor_label order by f.id limit 1) as floor_no
            from cad_import_sheets s where s.job_id = ? and s.sheet_key = ? and s.geometry_file is not null
            """, jobId, key);
        if (sheets.isEmpty()) {
            throw bad("请选择本任务的 V2 图纸");
        }
        var sheet = sheets.get(0);
        var region = object(text(sheet.get("bounds")));
        region.put("layout", text(sheet.get("layout_name")).isBlank() ? "Model" : text(sheet.get("layout_name")));
        region.put("title", text(sheet.get("sheet_title")).isBlank() ? "待补图名" : text(sheet.get("sheet_title")));
        region.put("floorNo", sheet.get("floor_no"));
        Map<String, Object> selection = new LinkedHashMap<>();
        if (input.containsKey("pointsOnly") && !(input.get("pointsOnly") instanceof Boolean)) throw bad("仅补点位选项无效");
        if (Boolean.TRUE.equals(input.get("pointsOnly"))) selection.put("pointsOnly", true);
        selection.put("sheetKey", key);
        selection.put("layers", strings(input.get("layers"), 200));
        selection.put("sheetRegion", region);
        selection.put("primary", Boolean.TRUE.equals(sheet.get("primary_floor_plan")));
        if (input.get("bounds") != null) {
            if (!(input.get("bounds") instanceof List<?> list) || list.size() != 4
                || list.stream().anyMatch(value -> !(value instanceof Number n) || !Double.isFinite(n.doubleValue()) || n.doubleValue() < 0 || n.doubleValue() > 100)) {
                throw bad("局部识别范围必须是 0–100 的图纸百分比");
            }
            double[] bounds = list.stream().mapToDouble(n -> ((Number) n).doubleValue()).toArray();
            if (bounds[0] >= bounds[2] || bounds[1] >= bounds[3]) {
                throw bad("局部识别区域面积无效");
            }
            selection.put("bounds", list);
        }
        return selection;
    }

    void saveRunReport(long runId, Map<String, Object> result) {
        Map<String, Object> report = new LinkedHashMap<>();
        for (String key : List.of("schemaVersion", "engineVersion", "sourceFormat", "qualityReport", "performance",
                                 "legends", "geometryFiles", "summary", "selection", "candidateDiff", "reparseDiff", "selectionGeometry")) {
            if (result.containsKey(key)) {
                report.put(key, result.get(key));
            }
        }
        jdbc.update("update cad_parse_runs set report = ?::jsonb where id = ?", json(report), runId);
        for (var group : rows(result.get("unknownSymbolGroups"))) {
            jdbc.update("insert into cad_unknown_symbol_groups(run_id, group_key, payload) values (?, ?, ?::jsonb)",
                runId, group.get("key"), json(group));
        }
        for (var issue : rows(result.get("issues"))) {
            jdbc.update("insert into cad_recognition_issues(run_id, payload) values (?, ?::jsonb)", runId, json(issue));
        }
    }

    public Map<String, Object> report(long jobId) {
        var items = jdbc.queryForList("""
            select parse_token::text as "parseToken", status, snapshot->'selection' is not null as "local",
                finished_at as "finishedAt", report::text as report
                from cad_parse_runs where job_id = ? and not jsonb_exists(snapshot, 'repairSheetId') order by id desc limit 20
            """, jobId);
        for (var item : items) {
            item.put("report", object(text(item.get("report"))));
        }
        return Map.of("runs", items);
    }

    public List<Map<String, Object>> diagnostics(long jobId, boolean groups) {
        String table = groups ? "cad_unknown_symbol_groups" : "cad_recognition_issues";
        return jdbc.query("""
            select x.payload::text from %s x join cad_parse_runs r on r.id = x.run_id
                join cad_import_jobs j on j.id = r.job_id and j.deleted_at is null
                where r.job_id = ? and r.parse_token = j.v2_result_token order by x.id
            """.formatted(table), (rs, index) -> object(rs.getString(1)), jobId);
    }

    void evidence(long jobId, String kind, long candidateId, Map<String, Object> row) {
        String level = text(row.get("confidenceLevel"));
        if (level.isBlank()) {
            return;
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        for (String key : List.of("evidence", "sourceHandles", "sourceEntities", "warnings", "templateId", "templateVersion", "mergeSuggestions")) {
            if (row.get(key) != null) {
                evidence.put(key, row.get(key));
            }
        }
        jdbc.update("""
            insert into cad_candidate_evidence(job_id, candidate_type, candidate_id, confidence_level, evidence)
                values (?, ?, ?, ?, ?::jsonb)
            """, jobId, kind, candidateId, level, json(evidence));
    }

    void storeExtras(long sheetId, Map<String, Object> sheet) {
        for (var symbol : rows(sheet.get("symbols"))) {
            jdbc.update("insert into cad_symbol_instances(sheet_id, symbol_key, payload) values (?, ?, ?::jsonb) on conflict do nothing",
                sheetId, symbol.get("key"), json(symbol));
        }
        for (var asset : rows(sheet.get("assets"))) {
            String kind = Set.of("CABINET", "WALL_CABINET").contains(text(asset.get("category"))) ? "CABINET" : "DEVICE";
            insertCandidate(kind, sheetId, asset);
        }
        rows(sheet.get("routes")).forEach(row -> insertCandidate("ROUTE", sheetId, row));
        rows(sheet.get("topologyCandidates")).forEach(row -> insertCandidate("TOPOLOGY", sheetId, row));
    }

    private void insertCandidate(String kind, long sheet, Map<String, Object> row) {
        jdbc.update("insert into " + CANDIDATE_TABLES.get(kind)
                + " (sheet_id, engine_key, payload) values (?, ?, ?::jsonb) on conflict do nothing",
            sheet, bounded(row.get("key"), 128), json(row));
    }

    public Map<String, Object> geometry(long jobId, long sheetId) {
        var sheet = jdbc.queryForList("select sheet_key, registration_json::text from cad_import_sheets where job_id = ? and id = ?", jobId, sheetId);
        if (sheet.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "图纸不存在");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("rooms", jdbc.query("""
            select g.room_candidate_id, g.space_type, g.geometry::text, g.coordinate_sheet_id
                from cad_room_geometries g join cad_room_candidates c on c.id = g.room_candidate_id
                where c.job_id = ? and g.coordinate_sheet_id = ? order by c.id
            """, (rs, index) -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", rs.getLong(1));
                row.put("spaceType", rs.getString(2));
                row.put("geometry", rs.getString(3) == null ? null : object(rs.getString(3)));
                row.put("sheetId", rs.getLong(4));
                return row;
            }, jobId, sheetId));
        CANDIDATE_TABLES.forEach((kind, table) -> result.put(kind, candidates(kind, sheetId)));
        result.put("symbols", jdbc.query("select payload::text from cad_symbol_instances where sheet_id = ? order by id",
            (rs, index) -> object(rs.getString(1)), sheetId));
        return result;
    }

    List<Map<String, Object>> candidates(String kind, long sheetId) {
        return jdbc.query("select id, payload::text, decision::text from " + CANDIDATE_TABLES.get(kind)
                + " where sheet_id = ? order by id", (rs, index) -> {
            Map<String, Object> row = object(rs.getString(2));
            row.put("id", rs.getLong(1));
            row.put("kind", kind);
            if (rs.getString(3) != null) {
                row.put("decision", object(rs.getString(3)));
            }
            return row;
        }, sheetId);
    }

    public List<Map<String, Object>> publishedGeometry(long floorId) {
        return jdbc.query("""
            select f.id, f.job_id, f.sheet_id, f.feature_type, f.target_id, f.payload::text,
                source.registration_json::text, target.id
            from cad_floor_plan_features f
                left join cad_import_sheets source on source.id = f.sheet_id
                left join cad_import_sheets target on source.job_id = target.job_id
                    and source.registration_json->>'targetSheetKey' = target.sheet_key
                where f.floor_id = ? order by f.id
            """, (rs, index) -> {
                Map<String, Object> row = object(rs.getString(6));
                row.put("id", rs.getLong(1));
                row.put("jobId", rs.getLong(2));
                row.put("sheetId", rs.getObject(3));
                row.put("featureType", rs.getString(4));
                row.put("targetId", rs.getObject(5));
                if (rs.getString(7) != null && rs.getObject(8) != null) {
                    row.put("registration", object(rs.getString(7)));
                    row.put("targetSheetId", rs.getLong(8));
                }
                return row;
            }, floorId);
    }
}
