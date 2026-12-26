from __future__ import annotations

import hashlib
import math
import re
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from itertools import islice, pairwise

import cv2
import networkx as nx
import numpy as np
from scipy.optimize import linear_sum_assignment
from scipy.spatial import cKDTree
from shapely import LineString, Point, STRtree, box

from .contracts import CATEGORIES, SERVICE_TYPES
from .entities import Entity, TEXT
from .sheets import EXCLUSION, covers, percent, size
from .spaces import position, proof

ID_TYPES = {
    "D": "DATA", "AP": "AP", "JK": "SURVEILLANCE", "MJ": "ACCESS_CONTROL",
    "TEL": "VOICE", "T": "VOICE", "电话": "VOICE",
}
PATTERNS = [(re.compile(re.escape(key) + r"[-_]?\d+", re.I), value, key + "#") for key, value in ID_TYPES.items()]
LABEL_SEPARATOR = re.compile(r"\s*[/、,，;；\n]+\s*")
ASSET_TYPES = {
    "单网口|双网口|一个数据点|两个数据点|网络信息点|信息插座|网络插座|DATA[ _-]?(?:SOCKET|OUTLET)|PDS[ _-]?SOCKET": ("INFORMATION_POINT", "DATA"),
    "电话插座|语音插座|VOICE[ _-]?(?:SOCKET|OUTLET)|TEL[ _-]?SOCKET": ("INFORMATION_POINT", "VOICE"),
    "^AP$|AP点|无线信息点|AP[ _-]?SOCKET": ("INFORMATION_POINT", "AP"),
    "摄像机|变焦镜头|摄像头信息点|CAMERA[ _-]?OUTLET": ("INFORMATION_POINT", "SURVEILLANCE"),
    "门禁信息点|ACCESS[ _-]?OUTLET": ("INFORMATION_POINT", "ACCESS_CONTROL"),
    "打印机信息点|PRINTER[ _-]?OUTLET": ("INFORMATION_POINT", "PRINTER"),
    "壁挂机柜|WALL[ _-]?(?:RACK|CABINET)": ("WALL_CABINET", "OTHER"),
    "弱电箱|WEAK[ _-]?CURRENT[ _-]?BOX": ("WEAK_CURRENT_BOX", "OTHER"),
    "机柜|CABINET|SERVER[ _-]?RACK": ("CABINET", "OTHER"),
    "摄像头|摄像机|CAMERA|CCTV": ("CAMERA", "SURVEILLANCE"),
    "门禁|ACCESS[ _-]?CONTROL": ("ACCESS_DEVICE", "ACCESS_CONTROL"),
    "无线接入点|无线AP|ACCESS[ _-]?POINT|WIFI_AP": ("ACCESS_POINT", "AP"),
    "交换机|NETWORK[ _-]?SWITCH|SWITCH": ("SWITCH", "OTHER"),
    "配线架|PATCH[ _-]?PANEL": ("PATCH_PANEL", "OTHER"),
    "DTU": ("DTU", "OTHER"),
    "不间断电源|UPS": ("UPS", "OTHER"),
    "连接节点|JUNCTION": ("JUNCTION", "OTHER"),
    "竖井|RISER": ("RISER", "OTHER"),
}
CLASSES = [(re.compile(r"(?<![A-Z0-9])(?:" + label + r")(?=$|[^A-Z]|[0-9])", re.I), *value)
           for label, value in ASSET_TYPES.items()]
GLYPH_LAYERS = {"DATA_POINT", "VOICE_POINT", "CAMERA", "ACCESS_CONTROL", "AP", "CABINET", "LEGEND"}
CANDIDATE_LIMIT = 40_000
IMAGE_BUDGET = 2500


def classification(text):
    for pattern, kind, service in CLASSES:
        if pattern.search(text):
            count = re.search(r"([1-9]|1[0-6])\s*(?:口|PORT)|([单双二四])口", text, re.I)
            ports = int(count[1]) if count and count[1] else {"单": 1, "双": 2, "二": 2, "四": 4}.get(count[2], 1) if count else 1
            return kind, service, 2 if re.search("双网口|两个数据点", text) else ports
    return None


def identifier_rules(snapshot):
    rules = []
    for row in snapshot:
        pattern, service = row.get("sourcePattern", ""), row.get("serviceType")
        if len(pattern) > 128 or pattern.count("#") != 1 or service not in SERVICE_TYPES:
            raise ValueError("楼栋 CAD 编号规则不合法")
        rules.append((re.compile(re.escape(pattern).replace(r"\#", r"\d+"), re.I), service, pattern))
    return rules + PATTERNS


def identifiers(value, rules):
    ids = []
    for part in LABEL_SEPARATOR.split(value.strip().upper()):
        match = next(((part, service, pattern) for rx, service, pattern in rules if rx.fullmatch(part)), None)
        if match is None:
            return []
        ids.append(match)
    return list(dict.fromkeys(ids))[:16]


@dataclass(slots=True)
class Glyph:
    entity: Entity
    paths: tuple = ()
    evidence_entities: list[Entity] = field(default_factory=list)
    template: dict | None = None
    method: str = ""
    label_entity: Entity | None = None
    label_method: str = ""
    linked_labels: list = field(default_factory=list)
    leader_probe: tuple | None = None
    compatible_ids: frozenset[str] = frozenset()
    identifier_evidence: list[dict] = field(default_factory=list)
    identifier_conflict: bool = False

    @property
    def point(self):
        return self.entity.point

    @property
    def key(self):
        return "G-" + hashlib.sha256(self.entity.entity_id.encode()).hexdigest()[:20]


def sample(paths):
    points = []
    for path in paths[:32]:
        if len(path) < 2:
            continue
        indexes = np.linspace(0, len(path) - 1, min(24, len(path))).astype(int)
        for i in indexes:
            points.append(path[i])
        if len(path) == 2:
            a, b = np.asarray(path)
            points.extend([(2*a + b)/3, (a + 2*b)/3])
    if len(points) < 2:
        return None
    array = np.asarray(points, dtype=float)
    if array.ndim != 2 or array.shape[1] != 2 or not np.isfinite(array).all():
        return None
    return array - array.mean(axis=0)


def normal_paths(paths, *, keep_size=False):
    cloud = sample(paths)
    if cloud is None:
        return []
    data = np.asarray([p for line in paths for p in line], dtype=float)
    span = np.linalg.norm(data.max(axis=0) - data.min(axis=0))
    if not span > 0:
        return []
    center = (data.max(axis=0) + data.min(axis=0)) / 2
    return [np.round((np.asarray(line) - center) / (1 if keep_size else span), 5).tolist()
            for line in paths[:32] if 2 <= len(line) <= 256]


def capture_selection(entities, bounds, layers):
    clip = box(*bounds)
    paths, sources = [], []
    for entity in entities:
        if not entity.paths or layers and entity.layer not in layers:
            continue
        contributed = False
        for path in entity.paths:
            if len(path) < 2:
                continue
            part = LineString(path).intersection(clip)
            segments = [part] if part.geom_type == "LineString" else getattr(part, "geoms", ())
            for segment in segments:
                if segment.geom_type != "LineString" or segment.length == 0:
                    continue
                if len(paths) == 32 or len(segment.coords) > 256:
                    return {"state": "TOO_COMPLEX", "message": "框内图元超出模板容量，请缩小区域或指定图层"}
                paths.append(tuple(segment.coords))
                contributed = True
        if contributed:
            sources.append(entity.reference())
    geometry = normal_paths(paths, keep_size=True)
    if not geometry:
        return {"state": "EMPTY", "message": "框内没有可作为符号模板的几何图元"}
    return {"state": "READY", "geometry": geometry, "sourceEntities": sources,
            "layerAliases": sorted({entity["layer"] for entity in sources})}


def normalized(cloud):
    radius = np.linalg.norm(cloud, axis=1).max()
    return cloud / max(radius, 1e-12), radius


def rotators(cloud):
    _, vectors = np.linalg.eigh(cloud.T @ cloud)
    major = vectors[:, -1]
    return math.atan2(major[1], major[0])


def rotate(cloud, angle):
    c, s = math.cos(angle), math.sin(angle)
    return cloud @ np.array([[c, s], [-s, c]])


def raster(paths, angle, scale, flip=False):
    image = np.zeros((96, 96), dtype=np.uint8)
    for path in paths:
        point = np.asarray(path)
        if flip:
            point = point * [-1, 1]
        transformed = np.rint(rotate(point, angle) * (65 * scale) + 47.5).astype(np.int32)
        cv2.polylines(image, [transformed], False, 255, 2)
    return image


def shape_distance(source, reference, template):
    first, magnitude = normalized(source)
    second, expected = normalized(reference)
    if not template.get("allowScale", True) and not .90 < magnitude / max(expected, 1e-9) < 1.10:
        return float("inf")
    tree = cKDTree(second)
    best = float("inf")
    for flipped in (False, True) if template.get("allowMirror", False) else (False,):
        candidate = first * [-1, 1] if flipped else first
        delta = rotators(second) - rotators(candidate)
        angles = (0., delta, delta + math.pi, delta + math.pi / 2, delta - math.pi / 2) if template.get("allowRotation", True) else (0.,)
        for angle in angles:
            fit = rotate(candidate, angle)
            forward = tree.query(fit)[0].mean()
            reverse = cKDTree(fit).query(second)[0].mean()
            best = min(best, float(forward + reverse) / 2)
    return best


def builtin_templates():
    aliases = [
        ("DATA", "DATA_SOCKET", ["DATA_OUTLET", "TO_SINGLE", "网络信息插座"]),
        ("VOICE", "VOICE_SOCKET", ["TEL_SOCKET", "电话插座"]),
        ("AP", "AP_SOCKET", ["AP_OUTLET", "无线信息点"]),
        ("SURVEILLANCE", "CAMERA_OUTLET", ["摄像头信息点"]),
        ("ACCESS_CONTROL", "ACCESS_OUTLET", ["门禁信息点"]),
        ("PRINTER", "PRINTER_OUTLET", ["打印机信息点"]),
    ]
    return [
        {"templateId": f"BUILTIN-{name}", "version": 1, "templateName": name, "category": "INFORMATION_POINT",
         "serviceType": service, "portCount": 1, "blockAliases": [name, *other], "layerAliases": [],
         "scope": "SYSTEM", "allowRotation": True, "allowScale": True, "allowMirror": False}
        for service, name, other in aliases
    ]


def allows_native_transform(glyph, template, has_geometry):
    if not glyph.entity.block:
        return True
    sx, sy, _ = glyph.entity.scale
    if sx * sy < 0 and not template.get("allowMirror", False):
        return False
    if not has_geometry and not template.get("allowScale", True) and not all(.90 < abs(s) < 1.10 for s in (sx, sy)):
        return False
    angle = glyph.entity.rotation + (180 if sx < 0 and sy < 0 else 0)
    return template.get("allowRotation", True) or abs(math.remainder(angle, 360)) < 1e-6


def block_template(glyph, templates, cloud):
    name = glyph.entity.block
    if not name:
        return None
    aliases = [ts for ts in templates if name.casefold() in {a.casefold() for a in ts.get("blockAliases", [])}]
    for template in aliases:
        reference = sample(template.get("geometry", []))
        if not allows_native_transform(glyph, template, reference is not None):
            continue
        if reference is None or (cloud is not None and shape_distance(cloud, reference, template) < .09):
            return template
    if aliases:
        return None
    detected = classification(name)
    if detected:
        kind, service, ports = detected
        template = {"category": kind, "serviceType": service, "portCount": ports, "blockAliases": [name]}
        if service == "SURVEILLANCE" and re.search("摄像机|变焦镜头", name):
            template["allowMirror"] = True
        if allows_native_transform(glyph, template, False):
            return template


def gather(entities, layer, diagonal, block_cache):
    children = defaultdict(list)
    for ent in entities:
        if ent.parent_id:
            children[ent.parent_id].append(ent)
    glyphs = []
    for ent in entities:
        if not ent.block or not ent.point:
            continue
        local = children.get(ent.entity_id, ())
        explicit = classification(ent.block) or ent.attributes or layer(ent) in GLYPH_LAYERS
        if not explicit and (len(local) < 1 or len(local) > 32 or ent.parent_id is None and len(local) > 16):
            continue
        if not explicit and not any(e.paths for e in local):
            continue
        key = ent.block.casefold()
        if key not in block_cache:
            block = ent.raw.block()
            paths = []
            if block is not None:
                from .entities import geometry
                for raw in islice(block, 64):
                    if raw.dxftype() in {"INSERT", "ATTRIB", "ATTDEF"}:
                        continue
                    try:
                        paths.extend(geometry(raw))
                    except (TypeError, ValueError, AttributeError):
                        continue
                    if len(paths) >= 32:
                        break
            block_cache[key] = tuple(paths[:32])
        paths = tuple(p for e in islice(iter(local), 32) for p in e.paths if len(p) <= 256)
        if not paths:
            paths = block_cache[key]
        if not explicit and paths:
            coordinates = [p for line in paths for p in line]
            if math.dist(tuple(map(min, zip(*coordinates))), tuple(map(max, zip(*coordinates)))) > diagonal * .055:
                continue
        glyph = Glyph(ent, paths, [ent])
        if layer(ent) == "ACCESS_CONTROL" and paths and any(c.text.strip().upper() == "EL" for c in local):
            glyph.template = {"category": "INFORMATION_POINT", "serviceType": "ACCESS_CONTROL", "portCount": 1}
            glyph.method = "BLOCK_MARK"
        glyphs.append(glyph)
        if len(glyphs) > CANDIDATE_LIMIT:
            raise ValueError("单图符号候选超出限制")
    # Assemble exploded glyphs from connected strokes on symbol/legend layers.
    by_layer = defaultdict(list)
    for ent in entities:
        if ent.paths and layer(ent) in GLYPH_LAYERS and ent.kind not in {"HATCH", "LEADER"}:
            by_layer[(ent.layer, ent.parent_id)].append(ent)
    for rows in by_layer.values():
        if len(rows) > CANDIDATE_LIMIT:
            continue
        graph = nx.Graph()
        graph.add_nodes_from(range(len(rows)))
        quantum = max(diagonal * .00003, 1e-8)
        strokes = [(index, path) for index, e in enumerate(rows) for path in e.paths if len(path) > 1]
        tree = STRtree([LineString(path) for _, path in strokes])
        for index, path in strokes:
            for point in (path[0], path[-1]):
                adjacent = tree.query(Point(point), predicate="dwithin", distance=quantum)
                if len(adjacent) > 32:
                    continue
                graph.add_edges_from((index, strokes[j][0]) for j in adjacent if strokes[j][0] != index)
        for connected in nx.connected_components(graph):
            if not 1 <= len(connected) <= 24:
                continue
            members = [rows[i] for i in sorted(connected)]
            paths = tuple(p for e in members for p in e.paths if 2 <= len(p) <= 256)
            coords = [p for path in paths for p in path]
            if not coords:
                continue
            x, y = map(min, zip(*coords))
            xx, yy = map(max, zip(*coords))
            if not 0 < math.hypot(xx - x, yy - y) <= diagonal * .045:
                continue
            head = members[0]
            anchor = Entity(head.raw, "EXPLODED_SYMBOL", head.handle, head.entity_id + "/glyph", head.layer, head.layout,
                            point=((x+xx)/2, (y+yy)/2), bounds=(x, y, xx, yy))
            glyphs.append(Glyph(anchor, paths, members))
    return glyphs, children


def exclusions(entities, glyphs, bounds, layer, enabled):
    # Legend/table headers and named layers supply spatial evidence for exclusion.
    sections = []
    legends = []
    diagonal = size(bounds)
    headers = [e for e in entities if e.point and e.text and EXCLUSION.match(e.text.strip())]
    for e in headers:
        x, y = e.point
        candidates = [g.entity.bounds for g in glyphs if layer(g.entity) == "LEGEND" and g.entity.bounds
                      and math.dist(e.point, g.point) <= diagonal * .18]
        if candidates:
            region = (min(x, *(b[0] for b in candidates)), min(y, *(b[1] for b in candidates)),
                      max(x, *(b[2] for b in candidates)), max(y, *(b[3] for b in candidates)))
            margin = diagonal * .008
            region = (region[0] - margin, region[1] - margin, region[2] + margin, region[3] + margin)
        else:
            region = (x - diagonal * .025, y - diagonal * .055, x + diagonal * .10, y + diagonal * .007)
        sections.append(region)
    if enabled:
        texts = [e for e in entities if e.point and e.text and classification(e.text)
                 and (layer(e) == "LEGEND" or any(covers(b, e.point) for b in sections))]
        if texts and glyphs:
            tree = cKDTree([g.point for g in glyphs])
            used = set()
            for label in sorted(texts, key=lambda e: e.parent_id is not None):
                if e.parent_id and e.text.strip().upper() in {"AP", "D", "2D", "C", "EL", "KP"}:
                    continue
                nearby = tree.query_ball_point(label.point, diagonal * .035)
                candidates = [glyphs[i] for i in nearby if glyphs[i].key not in used
                              and (layer(glyphs[i].entity) == "LEGEND" or any(covers(b, glyphs[i].point) for b in sections))]
                if not candidates:
                    continue
                kind, service, ports = classification(label.text)
                compatible = [g for g in candidates if not g.entity.block or
                              classification(g.entity.block) in (None, (kind, service, ports))]
                if not compatible:
                    continue
                glyph = min(compatible, key=lambda g: (not g.entity.block, math.dist(g.point, label.point)))
                used.add(glyph.key)
                legends.append({
                    "key": glyph.key, "label": label.text[:255], "category": kind, "serviceType": service,
                    "portCount": ports, "blockAliases": [glyph.entity.block] if glyph.entity.block else [],
                    "layerAliases": [], "geometry": normal_paths(glyph.paths, keep_size=True), "confirmationRequired": True,
                    "sourceHandles": [glyph.entity.handle, label.handle], **position(glyph.point, bounds),
                })
    # A legend is local evidence, never a persisted template. Ambiguous
    # aliases and explicit user templates must not be overridden.
    aliases = defaultdict(set)
    for legend in legends:
        if legend["category"] == "INFORMATION_POINT":
            for name in legend["blockAliases"]:
                aliases[name].add((legend["serviceType"], legend["portCount"]))
    for glyph in glyphs:
        choices = aliases.get(glyph.entity.block)
        if choices and len(choices) == 1 and not classification(glyph.entity.block) and not glyph.template:
            service, capacity = next(iter(choices))
            glyph.template = {"category": "INFORMATION_POINT", "serviceType": service, "portCount": capacity}
            glyph.method = "LEGEND_ALIAS"
    return sections, legends


def match_glyphs(glyphs, templates, image_enabled, issues):
    choices = [(ts, sample(ts.get("geometry", []))) for ts in templates if ts.get("category") in CATEGORIES]
    choices = [(ts, cloud) for ts, cloud in choices if cloud is not None]
    image_budget = IMAGE_BUDGET
    vector_budget = 24_000
    prepared = {}
    matching_cache = {}
    explicit_aliases = {a.casefold() for ts in templates if ts.get("templateId") for a in ts.get("blockAliases", [])}
    for glyph in glyphs:
        cloud = sample(glyph.paths)
        if glyph.entity.block.casefold() in explicit_aliases:
            glyph.template, glyph.method = None, ""
        template = block_template(glyph, templates, cloud)
        if template:
            glyph.template, glyph.method = template, "BLOCK_TEMPLATE" if template.get("templateId") else "NAMED_BLOCK"
            continue
        if cloud is None:
            continue
        cache_key = None
        if glyph.entity.block:
            cache_key = (str(normal_paths(glyph.paths, keep_size=True)), glyph.entity.layer, glyph.entity.scale[:2])
            if cache_key in matching_cache:
                glyph.template, glyph.method = matching_cache[cache_key]
                continue
        ranked = []
        for candidate, reference in choices:
            if not allows_native_transform(glyph, candidate, True):
                continue
            if candidate.get("layerAliases") and glyph.entity.layer.casefold() not in {a.casefold() for a in candidate["layerAliases"]}:
                continue
            if vector_budget <= 0:
                break
            vector_budget -= 1
            distance = shape_distance(cloud, reference, candidate)
            if math.isfinite(distance):  # A rejected physical size must never reach normalized image matching.
                ranked.append((distance, candidate))
        ranked.sort(key=lambda value: value[0])
        if ranked and ranked[0][0] < .09 and (len(ranked) == 1 or ranked[1][0] - ranked[0][0] > .021):
            glyph.template, glyph.method = ranked[0][1], "VECTOR_TEMPLATE"
        elif image_enabled and (paths := normal_paths(glyph.paths)):
            best = []
            for _, candidate in ranked[:8]:
                for flip in (False, True) if candidate.get("allowMirror", False) else (False,):
                    template_key = (id(candidate), flip)
                    if template_key not in prepared:
                        prepared[template_key] = raster(normal_paths(candidate["geometry"]), 0., 1., flip)
                    image = prepared[template_key]
                    angles = range(0, 360, 15) if candidate.get("allowRotation", True) else (0,)
                    scales = (.85, 1., 1.15) if candidate.get("allowScale", True) else (1.,)
                    scores = []
                    for angle in angles:
                        for scale in scales:
                            if image_budget <= 0:
                                break
                            image_budget -= 1
                            patch = raster(paths, math.radians(angle), scale)
                            value = cv2.matchTemplate(patch, image, cv2.TM_CCORR_NORMED)[0, 0]
                            scores.append(float(value))
                        if image_budget <= 0:
                            break
                    if scores:
                        best.append((max(scores), candidate))
            by_match = {id(c): (score, c) for score, c in sorted(best, key=lambda item: item[0])}
            rank = sorted(by_match.values(), key=lambda item: item[0], reverse=True)
            if rank and rank[0][0] > .79 and (len(rank) == 1 or rank[0][0] - rank[1][0] > .05):
                glyph.template, glyph.method = rank[0][1], "IMAGE_TEMPLATE"
        if cache_key is not None:
            matching_cache[cache_key] = glyph.template, glyph.method
    if image_budget <= 0 or vector_budget <= 0:
        issues.append({"code": "SYMBOL_MATCH_BUDGET", "message": "符号匹配已达到计算预算，剩余候选保留待复核"})


IDENTIFIER_PRIORITY = ("INSERT_ATTRIB", "LEADER", "BLOCK_TEXT", "ADJACENT_TEXT", "LOCAL_OPTIMAL_MATCH")
IDENTIFIER_TAG = re.compile(
    r"(?:INFO(?:RMATION)?_?POINT|POINT|SOCKET|OUTLET|PORT)[_.-]?(?:ID|NO|NUMBER|CODE)(?:[_.-]?([1-9]|1[0-6]))?",
    re.I,
)


def attribute_slot(entity):
    if entity.kind != "ATTRIB":
        return None
    match = IDENTIFIER_TAG.fullmatch(entity.raw.dxf.tag)
    return int(match[1] or 1) if match else None


def connected_leaders(entities, glyphs, labels, radius):
    if not labels or not glyphs:
        return
    glyph_tree = cKDTree([g.point for g in glyphs])
    label_tree = cKDTree([e.point for e, _ in labels])
    handles = defaultdict(list)
    for index, (label, _) in enumerate(labels):
        handles[label.handle].append(index)
    for leader in entities:
        if leader.kind != "LEADER" or not leader.paths:
            continue
        tip, tail = leader.paths[0][0], leader.paths[0][-1]
        direct = []
        for index in glyph_tree.query_ball_point(tip, radius * .25):
            glyph = glyphs[index]
            tolerance = max(radius * .008, 1e-7)
            point = Point(tip)
            if math.dist(glyph.point, tip) <= tolerance or any(
                LineString(path).distance(point) <= tolerance for path in glyph.paths if len(path) >= 2
            ):
                direct.append(index)
        if len(direct) != 1:
            continue
        known = handles.get(leader.raw.dxf.get("annotation_handle"), [])
        if len(known) > 1:
            continue
        if known:
            index = known[0]
        else:
            candidates = label_tree.query_ball_point(tail, radius * .5)
            if not candidates:
                continue
            ordered = sorted((math.dist(tail, labels[i][0].point), i) for i in candidates)
            if len(ordered) > 1 and ordered[1][0] - ordered[0][0] < radius * .04:
                continue
            index = ordered[0][1]
        label, values = labels[index]
        yield direct[0], label, values, leader, tail


def select_identifier_evidence(glyph, items, consumed, issues):
    if not items:
        return
    items.sort(key=lambda item: (IDENTIFIER_PRIORITY.index(item[0]), attribute_slot(item[1]) or 0,
                                 item[1].entity_id, item[3].entity_id if item[3] else ""))
    method, label, values, leader, tail = items[0]
    selected = list(values)
    if method == "INSERT_ATTRIB":
        slots = {attribute_slot(label)}
        for source, attr, numbers, _, _ in items[1:]:
            slot = attribute_slot(attr)
            if source == method and slot not in slots:
                selected.extend(numbers)
                slots.add(slot)
    if method == "LOCAL_OPTIMAL_MATCH" and len(items) > 1:
        # Ordered logical slots are allowed only for an explicitly multi-port template.
        selected = [value for item in items for value in item[2]]
    glyph.label_method, glyph.label_entity = method, label
    glyph.linked_labels = list(dict.fromkeys(selected))[:16]
    glyph.leader_probe = tail if leader else None
    primary = {(value, service) for value, service, _ in glyph.linked_labels}
    for source, entity, numbers, connection, _ in items:
        consumed.add(entity.entity_id)
        glyph.evidence_entities.append(entity)
        evidence = {
            "method": source, "entityId": entity.entity_id, "sourceHandle": entity.handle,
            "values": [{"identifier": value, "serviceType": service, "rule": rule}
                       for value, service, rule in numbers],
        }
        if source == "INSERT_ATTRIB":
            evidence["attributeTag"] = entity.raw.dxf.tag
        if connection:
            evidence["leaderHandle"] = connection.handle
            glyph.evidence_entities.append(connection)
        glyph.identifier_evidence.append(evidence)
        if any((value, service) not in primary for value, service, _ in numbers):
            glyph.identifier_conflict = True
    if glyph.identifier_conflict:
        issues.append({"code": "IDENTIFIER_CONFLICT", "message": "编号证据冲突，请逐项核对后确认",
                       "symbolKey": glyph.key, "sourceHandle": glyph.entity.handle,
                       "requiresManualConfirmation": True, "identifierEvidence": glyph.identifier_evidence})


def associate_labels(glyphs, children, entities, rules, bounds, issues, trace=None):
    labels = [(e, identifiers(e.text, rules)) for e in entities
              if e.kind in TEXT and e.point and e.text and (e.kind != "ATTRIB" or attribute_slot(e))]
    labels = [(e, values) for e, values in labels if values]
    consumed = set()
    by_entity = {e.entity_id: (e, values) for e, values in labels}
    targets = [g for g in glyphs if not g.template or g.template.get("category") == "INFORMATION_POINT"]
    evidence = defaultdict(list)
    owned = set()
    for i, glyph in enumerate(targets):
        for child in children.get(glyph.entity.entity_id, ()):
            if child.entity_id not in by_entity:
                continue
            label, values = by_entity[child.entity_id]
            method = "INSERT_ATTRIB" if label.kind == "ATTRIB" else "BLOCK_TEXT"
            evidence[i].append((method, label, values, None, None))
            owned.add(label.entity_id)
    external = [(e, v) for e, v in labels if e.entity_id not in owned and e.kind != "ATTRIB"]
    radius = size(bounds) * .022
    for i, label, values, leader, tail in connected_leaders(entities, targets, external, radius):
        evidence[i].append(("LEADER", label, values, leader, tail))
    for i, items in evidence.items():
        select_identifier_evidence(targets[i], items, consumed, issues)

    external = [(e, v) for e, v in external if e.entity_id not in consumed]
    pending = [g for g in targets if not g.linked_labels and g.template]
    rejected = Counter()

    def reject(reason, glyph=None, label=None):
        if trace is not None:
            rejected[reason] += 1
            if len(trace["rejectedExamples"]) < 1000:
                trace["rejectedExamples"].append({"reason": reason, "glyphKey": glyph.key if glyph else None,
                                                  "labelHandle": label.handle if label else None})

    if trace is not None:
        trace.update(labelCount=len(labels), externalCount=len(external), pendingGlyphCount=len(pending),
                     rejected=rejected, rejectedExamples=[])
    if not pending or not external:
        return labels, consumed
    label_tree = cKDTree([e.point for e, _ in external])
    label_offset = len(pending)
    components = nx.utils.UnionFind()
    label_types = [{t for _, t, _ in values} for _, values in external]
    glyph_types = [g.compatible_ids or {g.template["serviceType"]} for g in pending]
    for i, glyph in enumerate(pending):
        for j in label_tree.query_ball_point(glyph.point, radius):
            if not label_types[j] <= glyph_types[i]:
                reject("incompatible_service", glyph, external[j][0])
                continue
            if components[i] != components[label_offset + j]:
                components.union(i, label_offset + j)

    # Store connectivity without retaining each edge of dense groups.
    for cluster in sorted(components.to_sets(), key=min):
        gs = sorted(i for i in cluster if i < label_offset)
        ls = sorted(i - label_offset for i in cluster if i >= label_offset)
        if max(len(gs), len(ls)) > 120:
            reject("cluster_limit")
            continue
        if len(gs) == len(ls) == 1:
            entity, numbers = external[ls[0]]
            glyph = pending[gs[0]]
            if math.dist(entity.point, glyph.point) <= radius * .25:
                select_identifier_evidence(glyph, [("ADJACENT_TEXT", entity, numbers, None, None)], consumed, issues)
                continue
        # Separate text entities may label one multi-port insert. Keep an unassigned
        # option for every slot. A multi-ID text remains indivisible.
        slots = [i for i in gs for _ in range(
            min(16, pending[i].template.get("portCount", 1)) if all(len(external[j][1]) == 1 for j in ls) else 1)]
        cost = np.ones((len(slots), len(ls) + len(slots)), dtype=float)
        for a, i in enumerate(slots):
            for b, j in enumerate(ls):
                if label_types[j] <= glyph_types[i]:
                    distance = math.dist(pending[i].point, external[j][0].point)
                    if distance <= radius:
                        cost[a, b] = distance / radius
        matches = defaultdict(list)
        optimum = linear_sum_assignment(cost)
        minimum = cost[optimum].sum()
        assignment = [(a, b) for a, b in zip(*optimum) if b < len(ls)]
        for a, b in assignment:
            owner = slots[a]
            peers = [col for row, col in assignment if slots[row] == owner]
            alternatives = np.delete(cost[a, :len(ls)], peers)
            competitors = cost[np.asarray(slots) != owner, b]
            ambiguous = min(alternatives.min(initial=1.), competitors.min(initial=1.)) < cost[a, b] + .10
            # Compare complete assignments instead of rejecting a close neighbour
            # already needed by another label. Interchangeable slots share an owner.
            if ambiguous and len(slots) <= 48 and pending[owner].method == "NAMED_BLOCK":
                trial = cost.copy()
                trial[np.asarray(slots) == owner, b] = 2.
                gap = trial[linear_sum_assignment(trial)].sum() - minimum
                ambiguous = gap < .06
            if cost[a, b] >= .92 or ambiguous:
                reject("ambiguous_alternative", pending[owner], external[ls[b]][0])
                continue
            entity, numbers = external[ls[b]]
            matches[owner].append(("LOCAL_OPTIMAL_MATCH", entity, numbers, None, None))
        for i, items in matches.items():
            if len(items) > 1:
                if len({item[2][0][0] for item in items}) != len(items):
                    reject("duplicate_slot_label", pending[i])
                    continue
                issues.append({"code": "MULTIPORT_ORDER", "message": "多口符号关联多条文字，请核对端口顺序",
                               "symbolKey": pending[i].key})
            select_identifier_evidence(pending[i], items, consumed, issues)
    return labels, consumed


def symbol_results(glyphs, children, entities, rules, bounds, room_index, sheet, options, layer, issues, trace=None):
    # Independent geometry on a dedicated socket layer may anchor a nearby ID.
    # These tentative symbols become point candidates only with a matching label.
    existing = {g.entity.entity_id for g in glyphs if g.template}
    for glyph in glyphs:
        if glyph.template or glyph.entity.kind != "EXPLODED_SYMBOL":
            continue
        constituents = glyph.evidence_entities
        closed = any(len(path) >= 4 and math.dist(path[0], path[-1]) <= 1e-7 for path in glyph.paths)
        if (len(constituents) < 2 and not closed) or any(e.parent_id in existing for e in constituents):
            continue
        service = {"DATA_POINT": "DATA", "VOICE_POINT": "VOICE"}.get(layer(glyph.entity))
        if service:
            glyph.template = {"category": "INFORMATION_POINT", "serviceType": service, "portCount": 1}
            glyph.compatible_ids = frozenset({"DATA", "AP", "PRINTER"} if service == "DATA" else {"VOICE"})
            glyph.method = "LAYER_GLYPH"
    # Do not emit the internal outline of a recognized block as a second socket.
    glyphs = [g for g in glyphs if not (g.entity.kind == "EXPLODED_SYMBOL" and
              any(e.parent_id in existing for e in g.evidence_entities))]
    labels, consumed = associate_labels(glyphs, children, entities, rules, bounds, issues, trace)
    instances, points, assets = [], [], []
    groups = {}
    for glyph in glyphs:
        row = glyph.entity
        source = list({e.entity_id: e for e in glyph.evidence_entities}.values())
        template = glyph.template
        # Generic equipment and legend-derived sockets require an actual identifier.
        if not glyph.linked_labels and (glyph.method == "LAYER_GLYPH" or glyph.method in {"BLOCK_MARK", "LEGEND_ALIAS"}
                or (glyph.method == "NAMED_BLOCK" and re.search(r"单网口|双网口|^AP$|摄像机|变焦镜头", row.block, re.I))):
            template = None
        if template is None and glyph.linked_labels:
            kind = glyph.linked_labels[0][1]
            if len({p[1] for p in glyph.linked_labels}) == 1:
                template = {"category": "INFORMATION_POINT", "serviceType": kind, "portCount": len(glyph.linked_labels)}
                glyph.method = "BLOCK_IDENTIFIER"
        if template is None:
            geometry = normal_paths(glyph.paths)
            cloud = sample(glyph.paths)
            if not geometry or cloud is None:
                continue
            norm, _ = normalized(cloud)
            hist = np.histogram(np.linalg.norm(norm, axis=1), bins=8, range=(0, 1.01))[0]
            signature = f"{len(geometry)}:{','.join(str(int(v)) for v in hist)}:{row.block.casefold()}"
            key = "U-" + hashlib.sha256(signature.encode()).hexdigest()[:16]
            group = groups.setdefault(key, {
                "key": key, "count": 0, "members": [], "geometry": normal_paths(glyph.paths, keep_size=True),
                "blockAliases": [row.block] if row.block else [], "layerAliases": [row.layer],
            })
            group["count"] += 1
            group["members"].append({"key": glyph.key, "handle": row.handle, "layer": row.layer, **position(glyph.point, bounds)})
            continue
        category, service = template["category"], template.get("serviceType", "OTHER")
        if glyph.method == "LAYER_GLYPH":
            service = glyph.linked_labels[0][1]
        rotation = math.radians(row.rotation)
        distance = size(bounds) * .0012
        direction = (glyph.point[0] + math.cos(rotation) * distance, glyph.point[1] + math.sin(rotation) * distance) if (
            row.attributes.get("FACING") in ("FORWARD", "OUT") or template.get("orientationEvidence")
        ) else None
        room, room_method = room_index.locate(glyph.point, direction=direction, leader=glyph.leader_probe)
        if glyph.method == "LEGEND_ALIAS":
            level = "LOW"
            warnings = ["依据本图图例推断，需核对符号"]
        elif glyph.method == "LAYER_GLYPH":
            level = "LOW"
            warnings = ["图层几何和编号位置吻合，需复核符号类别"]
        else:
            level = "HIGH" if glyph.method == "BLOCK_TEMPLATE" and glyph.label_method == "INSERT_ATTRIB" and room else "MEDIUM"
            warnings = []
        if glyph.label_method == "LOCAL_OPTIMAL_MATCH" and len(glyph.identifier_evidence) > 1:
            warnings.append("多个编号文字的端口顺序须人工核对")
            glyph.identifier_conflict = True
        if glyph.identifier_conflict:
            level = "LOW"
            warnings.append("编号证据冲突，须逐项人工确认")
        if not room:
            warnings.append("房间归属待确认")
        attrs = row.attributes
        instance = {
            "key": glyph.key, "category": category, "serviceType": service, "portCount": template.get("portCount", 1),
            "blockName": row.block, "handle": row.handle, "layer": row.layer, "roomKey": room,
            "geometry": normal_paths(glyph.paths), **position(glyph.point, bounds),
            **proof(level, {"symbol": glyph.method, "identifier": glyph.label_method or "MISSING",
                            "position": "INSERT_ORIGIN" if row.block and not row.centered else "GLYPH_GEOMETRY", "room": room_method,
                            "identifierEvidence": glyph.identifier_evidence, "identifierConflict": glyph.identifier_conflict},
                    source, warnings, template),
        }
        if direction:
            instance["evidence"]["facing"] = [math.cos(rotation), math.sin(rotation)]
        instances.append(instance)
        if category == "INFORMATION_POINT" and options.detectInformationPoints and sheet.professional not in ("DETAIL", "SYSTEM_DIAGRAM"):
            identifiers_ = glyph.linked_labels[:16]
            count = max(len(identifiers_), min(int(template.get("portCount", 1)), 16))
            if glyph.method == "NAMED_BLOCK" and "双网口" in row.block and len(identifiers_) == 1:
                count = 1
                warnings.append("双口面板仅找到一个编号，核对另一口")
            for i in range(count):
                label = identifiers_[i] if i < len(identifiers_) else None
                point_warnings = [*warnings, *([] if label else ["缺少编号，须人工填写"])]
                points.append({
                    **instance, "key": f"{glyph.key}-{i+1}", "symbolKey": glyph.key,
                    "localId": label[0] if label else None, "serviceType": label[1] if label else service, "portIndex": i+1,
                    "confidenceLevel": level if label else "UNKNOWN", "warnings": point_warnings,
                    "issueMessage": "；".join(point_warnings) or ("属性块位置" if glyph.label_method == "INSERT_ATTRIB" else glyph.method),
                })
        elif options.detectCabinets and category not in {"JUNCTION", "RISER", "INFORMATION_POINT"}:
            code = next((attrs[k] for k in ("CABINET_ID", "DEVICE_ID", "EQUIPMENT_ID", "ID", "CODE", "TAG") if attrs.get(k)), None)
            assets.append({
                **instance, "code": code, "label": code or template.get("templateName") or row.block or category,
                "modelLabel": attrs.get("MODEL"), "rackLabel": attrs.get("CABINET_ID") or attrs.get("RACK"),
                "uPosition": attrs.get("U") or attrs.get("START_U"), "uHeight": attrs.get("U_HEIGHT"),
                "capacityU": attrs.get("CAPACITY_U"), "sheetType": sheet.professional,
            })
    if options.detectInformationPoints and sheet.professional not in ("DETAIL", "SYSTEM_DIAGRAM"):
        for ent, values in labels:
            if ent.entity_id in consumed or ent.kind == "ATTRIB" and ent.owner_point is None:
                continue
            for i, (value, service, rule) in enumerate(values):
                point = ent.owner_point or ent.point
                if not covers(bounds, point):
                    continue
                origin_type = "INSERT_ATTRIB" if ent.kind == "ATTRIB" else "BLOCK_TEXT" if ent.parent_id else "LABEL_ONLY"
                issue = "属性块位置" if origin_type == "INSERT_ATTRIB" else "编号文字候选，须核对真实符号"
                if (re.compile(re.escape(rule).replace(r"\#", r"\d+"), re.I).fullmatch(value)):
                    issue += f"；楼栋识别规则 {rule} 命中"
                points.append({
                    "key": f"L-{hashlib.sha256(ent.entity_id.encode()).hexdigest()[:20]}-{i+1}",
                    "handle": ent.handle, "layer": ent.layer, "localId": value, "serviceType": service,
                    **position(point, bounds), "issueMessage": issue,
                    **proof("LOW", {"identifier": origin_type, "rule": rule, "room": "REVIEW_REQUIRED"}, [ent], [issue]),
                })
    return instances, points, assets, list(groups.values())
