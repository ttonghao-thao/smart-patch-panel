from __future__ import annotations

import hashlib
import math
import re
from collections import Counter
from dataclasses import replace
from itertools import pairwise

import cv2
import numpy as np
from scipy.spatial import cKDTree
from shapely import LineString, Point, Polygon, STRtree, box, make_valid, polygonize_full, unary_union

from .entities import Entity
from .sheets import TITLE_RE, percent, size, title_text

ROOM_LABELS = re.compile(
    r"^(?:[一-龥A-Za-z0-9]{1,12}(?:室|间|仓库|通道|厅|库)\d{0,2}|男卫|女卫|更衣)$|办公室|会议室|机房|值班室|配电间|弱电间|配线间|设备间|库房|储藏|档案|财务|主任|院长|护士|病房|诊室|"
    r"治疗室|卫生间|大厅|走廊|电梯|楼梯|前室|休息室|接待室|教室|实验室|控制室|监控室|"
    r"(?i:office|meeting|server room|wiring room|corridor|classroom|lobby)|\d{2,4}[A-Z]?室"
)
SHORT_SPACES = {"垫料", "饲料", "缓冲", "一更", "二更", "医废", "样品", "供试品"}
SPACE_TYPES = (
    ("SERVER_ROOM", r"服务器|数据机房|数据中心|SERVER"),
    ("WIRING_ROOM", r"弱电间|配线|WIRING|弱电机房"),
    ("MONITOR_ROOM", r"监控|安防"),
    ("EQUIPMENT_ROOM", r"机房|设备间|配电间"),
    ("CORRIDOR", r"走廊|CORRIDOR"),
    ("PUBLIC_AREA", r"大厅|楼梯|电梯|前室|LOBBY"),
)
WIRING = frozenset(("SERVER_ROOM", "WIRING_ROOM", "MONITOR_ROOM", "EQUIPMENT_ROOM"))
MAX_SEGMENTS = 65_000


def position(point, bounds):
    x, y = percent(point, bounds)
    return {"sourceX": point[0], "sourceY": point[1], "xPercent": x, "yPercent": y}


def proof(level, evidence, entities=(), warnings=(), template=None):
    result = {
        "confidenceLevel": level, "evidence": evidence, "sourceHandles": list(dict.fromkeys(e.handle for e in entities)),
        "sourceEntities": [e.reference() for e in entities], "warnings": list(warnings),
    }
    if template is not None:
        result["templateId"] = template.get("templateId")
        result["templateVersion"] = template.get("version")
    return result


def path_to_geometry(paths, bounds):
    return [[percent(p, bounds) for p in points] for points in paths]


def oriented_wall_corners(segments, tolerance):
    # Snap small drafting gaps via local neighborhoods, preserving the existing endpoints.
    endpoints = [p for line in segments for p in line]
    if not endpoints:
        return segments
    tree = cKDTree(endpoints)
    coordinates = np.asarray(endpoints)
    cluster = tree.query_ball_point(coordinates, tolerance, return_length=True)
    neighbors = np.flatnonzero(cluster > 1)
    snapped = dict()
    for i in neighbors:
        if i not in snapped:
            indexes = tree.query_ball_point(coordinates[i], tolerance)
            p = tuple(coordinates[indexes].mean(axis=0))
            for j in indexes:
                snapped.setdefault(j, p)
    return [(snapped.get(i, a), snapped.get(i + 1, b))
            for i, (a, b) in zip(range(0, len(endpoints), 2), segments)]


def door_bridges(segments, doors, tolerance, diagonal):
    counts = Counter(p for segment in segments for p in segment)
    dangling = [p for p, count in counts.items() if count == 1]
    if not dangling or not doors:
        return []
    points = [Point(p) for p in dangling]
    tree = STRtree(points)
    used = set()
    bridges = []
    for door in doors:
        if not door.bounds or not 0 < size(door.bounds) < diagonal * .08:
            continue
        region = box(*door.bounds).buffer(max(2 * tolerance, size(door.bounds) * .20))
        local = [int(i) for i in tree.query(region, predicate="intersects") if i not in used]
        if not 2 <= len(local) <= 12:
            continue
        pairs = [(math.dist(dangling[i], dangling[j]), i, j) for i in local for j in local if i < j
                 and math.dist(dangling[i], dangling[j]) >= max(tolerance, size(door.bounds) * .45)]
        if pairs:
            length, i, j = min(pairs)
            if length <= size(door.bounds) * 1.4:
                bridges.append((dangling[i], dangling[j]))
                used.update((i, j))
    return bridges


# Distinguish references to other spaces from actual names, even on a room-label layer.
INSTRUCTION = re.compile(r"引至|引自|详见|示意|设权限|说明|接至|电梯头|需专业|注[:：]|(?:排风|送风|回风)(?!井|机房)")
SPACE_NAME = re.compile(r"^(?:[一-龥]{2,8}中心|电生理|液相色谱|水分分析|液体\d+|固体\d+|饲养\d+|文印|行政|人事|休闲阅读|茶水区|[一-龥]{2,8}部|露台)$|大堂|洽谈室|仓库|报告厅|备餐间|厨房|包间|活动区|母婴室|茶水间|休闲区|开放办公区|"
                        r"会议区|库区|接待区|休息区|库房|排风井|送风井|电井|管井|冷库|^\d+人会议$")


def enclosed_spaces(entities, bounds, layer, labels, unit_code, issues):
    """Recover interior voids, not the closed outlines of structural elements.

    Raster connectivity proposes an interior. Keep only bounded, single-label
    components stable at two gap scales, back-project rings into CAD coordinates.
    """
    mm = {1: 25.4, 2: 304.8, 4: 1., 5: 10., 6: 1000.}.get(unit_code)
    if not labels or not mm:
        return []
    x, y, xx, yy = bounds
    pitch = max(25. / mm, max(xx - x, yy - y) / 3072)
    if pitch * mm > 100 or min(xx-x, yy-y) < 40 * pitch:
        return []
    pad = 12
    width, height = (int(math.ceil(v / pitch)) + 2 * pad + 1 for v in (xx-x, yy-y))
    walls = np.zeros((height, width), dtype=np.uint8)
    origin = np.array((x, y))
    count = 0
    sources = []
    for entity in entities:
        if layer(entity) not in {"WALL", "COLUMN", "WINDOW", "DOOR"} or entity.kind not in {"LINE", "POLYLINE", "LWPOLYLINE"}:
            continue
        for path in entity.paths:
            if len(path) < 2:
                continue
            count += len(path)-1
            if count > MAX_SEGMENTS:
                issues.append({"code": "ENCLOSURE_LIMIT", "message": "建筑线段超过补充分析上限，保留矢量结果"})
                return []
            pixel = np.rint((np.asarray(path)-origin)/pitch + pad)
            if np.max(np.abs(pixel)) > 1e7:
                continue
            cv2.polylines(walls, [pixel.astype(np.int32)], False, 255, 1)
            sources.append(entity)
    if not count:
        return []

    def regions(gap):
        radius = max(1, round(gap / (2 * pitch * mm)))
        mask = cv2.morphologyEx(walls, cv2.MORPH_CLOSE, np.ones((2*radius+1,)*2, np.uint8))
        _, ids, stats, _ = cv2.connectedComponentsWithStats(255-mask, connectivity=4)
        exterior = set(np.r_[ids[pad, :], ids[-pad-1, :], ids[:, pad], ids[:, -pad-1]]) | {0}
        hits = {}
        for i, label in enumerate(labels):
            u, v = np.rint((np.array(label.point)-origin)/pitch + pad).astype(int)
            if 0 <= u < width and 0 <= v < height:
                k = int(ids[v, u])
                if k not in exterior:
                    hits.setdefault(k, []).append(i)
        return ids, stats, {values[0]: k for k, values in hits.items() if len(values) == 1}

    a, stats, candidates = regions(200)
    b, other_stats, other = regions(400)
    found = []
    source_index = STRtree([box(*e.bounds) if e.bounds else None for e in sources])
    for i, k in candidates.items():
        if i not in other:
            continue
        left, bottom, w, h, area = map(int, stats[k])
        window = np.s_[bottom:bottom+h, left:left+w]
        component = a[window] == k
        intersection = np.count_nonzero(component & (b[window] == other[i]))
        if intersection < .95 * max(area, other_stats[other[i], 4]):
            continue
        contours, hierarchy = cv2.findContours(component.astype(np.uint8), cv2.RETR_CCOMP, cv2.CHAIN_APPROX_SIMPLE)
        if not contours or len(contours) > 32 or sum(r[3] == -1 for r in hierarchy[0]) != 1:
            continue
        rings = []
        for contour in contours:
            # Preserve small holes. Reject the whole recovery if a hole cannot be represented.
            vertices = cv2.approxPolyDP(contour, .75, True).reshape(-1, 2)
            rings.append((vertices + (left-pad, bottom-pad))*pitch + origin)
        if any(len(r) < 3 or len(r) > 255 for r in rings):
            continue
        polygon = Polygon(rings[0], rings[1:])
        if not polygon.is_valid or not polygon.contains(Point(labels[i].point)):
            continue
        near = polygon.boundary.buffer(pitch * 3)
        handles = sorted({sources[j].handle for j in source_index.query(near, predicate="intersects")})
        found.append((polygon, {"pixelSizeCad": pitch, "gapChecksMm": [200, 400],
                                "boundaryHandles": handles[:64], "boundarySourceCount": len(handles)}))
    return found


# Keep bare integers (e.g. 101) and alphanumeric room numbers eligible.
# A unitless decimal is evidence only, never a measured floor area.
AREA_TEXT = re.compile(r"(?:(?:建筑|使用|净)?面积\s*[:：=]?\s*)?(\d+(?:\.\d+)?)\s*(㎡|m[²2]|平方米|平米)?", re.I)
MEASUREMENT = re.compile(r"(?:标高\s*[:：]?\s*[+±-]?|[+±-])\s*\d+(?:\.\d+)?\s*m?|"
                         r"\d+(?:\.\d+)?\s*(?:mm|cm|m|毫米|厘米|米)|"
                         r"\d+(?:\.\d+)?(?:\s*[x×*]\s*\d+(?:\.\d+)?){1,2}\s*(?:mm|cm|m)?", re.I)


def split_annotations(labels):
    names, annotations, inline = [], [], {}
    for entity in labels:
        text = entity.text.strip()
        lines = [part.strip() for part in text.splitlines() if part.strip()]
        if len(lines) == 2 and (match := AREA_TEXT.fullmatch(lines[1])) and not lines[1].isdecimal():
            if (ROOM_LABELS.search(lines[0]) or SPACE_NAME.search(lines[0])) and not INSTRUCTION.search(lines[0]):
                inline[entity.entity_id] = {"text": lines[1], "sourceHandle": entity.handle,
                                            "explicit": bool(match[2] or "面积" in lines[1])}
                names.append(replace(entity, text=lines[0]))
                continue
        area = AREA_TEXT.fullmatch(text)
        if area and not text.isdecimal():
            annotations.append((entity, bool(area[2] or "面积" in text)))
        elif not MEASUREMENT.fullmatch(text):
            names.append(entity)
    return names, annotations, inline


def attach_areas(rooms, annotations):
    if not rooms or not annotations:
        return
    # Pair only unique matches in the label's local coordinate system. Text
    # height is in drawing units and is independent of the drawing's scale.
    index = STRtree([Point(e.point) for e, _ in annotations])
    pairs = []
    for room, label, polygon in rooms:
        height = label.raw.dxf.get("char_height" if label.kind == "MTEXT" else "height", 0) if label.raw else 0
        if not height or height <= 0:
            continue
        angle = math.radians(label.rotation)
        c, s = math.cos(angle), math.sin(angle)
        x, y = label.point
        candidates = []
        for i in index.query(box(x-3*height, y-3*height, x+3*height, y+3*height)):
            entity, explicit = annotations[i]
            if entity.layer != label.layer or entity.parent_id != label.parent_id or not entity.raw:
                continue
            if abs(math.remainder(entity.rotation-label.rotation, 360)) > 5:
                continue
            if polygon is not None and not polygon.covers(Point(entity.point)):
                continue
            dx, dy = entity.point[0]-x, entity.point[1]-y
            if abs(dx*c + dy*s) > height or not .4*height <= dx*s - dy*c <= 2.5*height:
                continue
            if not explicit:
                small = entity.raw.dxf.get("char_height" if entity.kind == "MTEXT" else "height", 0)
                if not 0 < small < height or entity.raw.dxf.style != label.raw.dxf.style:
                    continue
            candidates.append(i)
        pairs.append((room, candidates))
    counts = Counter(i for _, hits in pairs for i in hits)
    for room, hits in pairs:
        if len(hits) == 1 and counts[hits[0]] == 1:
            entity, explicit = annotations[hits[0]]
            room["evidence"]["areaAnnotation"] = {
                "text": entity.text.strip(), "sourceHandle": entity.handle, "explicit": explicit,
            }


def detect_rooms(entities: list[Entity], bounds, layer, issues, trace=None, unit_code=0):
    clip = box(*bounds)
    diagonal = size(bounds)
    labels = [
        e for e in entities if e.point and e.text and len(e.text.strip()) <= 80 and not TITLE_RE.search(title_text(e.text))
        and (ROOM_LABELS.search(e.text) or SPACE_NAME.search(e.text.strip()) or (layer(e) == "ROOM_LABEL" and re.search(r"[\w\u4e00-\u9fff]", e.text)))
    ]
    names, annotations, inline = split_annotations(labels)
    if len(names) < len(labels):
        issues.append({"code": "ROOM_MEASUREMENT_TEXT", "message": f"已排除 {len(labels)-len(names)} 条疑似面积、标高或尺寸标注"})
    labels = names
    labelled_rooms = []
    # Short functional labels are ambiguous outside a layer already used
    # repeatedly for room names. Keep them review-only even in context.
    name_layers = Counter(e.layer for e in labels)
    known = {e.entity_id for e in labels}
    labels.extend(e for e in entities if e.point and e.entity_id not in known and name_layers[e.layer] >= 4
                  and e.text.strip() in SHORT_SPACES)
    instructions = [e for e in labels if INSTRUCTION.search(e.text)]
    if instructions:
        issues.append({"code": "ROOM_INSTRUCTION_TEXT", "message": f"{len(instructions)} 条疑似施工说明未用作房名",
                       "handles": [e.handle for e in instructions[:100]]})
        labels = [e for e in labels if not INSTRUCTION.search(e.text)]
    wall = [e for e in entities if layer(e) in {"WALL", "ROOM_LABEL"} and e.paths]
    segments = []
    explicit = []
    for e in wall:
        for path in e.paths:
            if len(path) >= 4 and path[0] == path[-1] and layer(e) == "ROOM_LABEL":
                geom = make_valid(Polygon(path))
                if geom.geom_type == "Polygon":
                    explicit.append((geom, e))
            elif layer(e) == "WALL" and e.kind not in {"HATCH", "ARC", "CIRCLE"}:
                segments.extend((a, b) for a, b in pairwise(path) if a != b)
    if len(segments) > MAX_SEGMENTS:
        raise ValueError("单图墙线数量超出空间分析限制，请按楼层或专业拆分")
    tolerance = diagonal * .00012
    segments = oriented_wall_corners(segments, tolerance)
    bridges = door_bridges(segments, [e for e in entities if layer(e) == "DOOR"], tolerance, diagonal)
    network = unary_union([LineString(e) for e in (*segments, *bridges) if e[0] != e[1]])
    if not network.is_empty:
        network = network.intersection(clip)
    cells, cuts, dangles, invalid = polygonize_full([network])
    excluded = Counter()
    if bridges:
        issues.append({"code": "DOOR_BOUNDARY_BRIDGES", "message": f"依据门图元修复 {len(bridges)} 处房间边界"})
    if len(dangles.geoms) or len(invalid.geoms):
        issues.append({"code": "OPEN_ROOM_BOUNDARY", "message": "部分墙线未形成有效闭合房间",
                       "dangles": len(dangles.geoms), "cuts": len(cuts.geoms), "invalidRings": len(invalid.geoms)})
    label_points = [Point(e.point) for e in labels]
    label_index = STRtree(label_points)
    polygons = []
    recovered = enclosed_spaces(entities, bounds, layer, labels, unit_code, issues)
    for polygon, source, extra in [*((p, e, None) for p, e in explicit),
                                   *((p, None, None) for p in cells.geoms),
                                   *((p, None, proof) for p, proof in recovered)]:
        x, y, xx, yy = polygon.bounds
        labeled = sorted(label_index.query(polygon, predicate="covers"))
        if extra and (len(labeled) != 1 or not polygon.contains(label_points[labeled[0]])):
            continue
        min_area = clip.area * (.000012 if labeled else .00012)
        if not clip.covers(polygon) or not min_area <= polygon.area < clip.area * .80:
            excluded["outside_frame_or_area"] += 1
            continue
        if min(xx - x, yy - y) < max(tolerance * 3, math.sqrt(polygon.area) * .05):
            excluded["too_narrow"] += 1
            continue
        if source is None and not labeled and polygon.area / ((xx-x) * (yy-y)) < .25:
            excluded["low_compactness"] += 1
            continue
        polygons.append((polygon, source, labeled, extra))
    polygon_index = STRtree([p[0] for p in polygons])
    rooms = []
    geometry = []
    assigned = set()
    for i, (polygon, source, local, extra) in enumerate(polygons):
        conflicts = []
        duplicate = False
        for j in polygon_index.query(polygon, predicate="intersects"):
            if j >= i:
                continue
            other, other_source, _, _ = polygons[j]
            shared = other.intersection(polygon).area
            if shared >= .94 * max(other.area, polygon.area):
                duplicate = True
                break
            if shared > .30 * min(other.area, polygon.area):
                conflicts.append("房间边界重叠")
        if extra and (conflicts or any(j in assigned for j in local)):
            excluded["conflicting_recovery"] += 1
            continue
        if duplicate:
            excluded["overlapping_duplicate"] += 1
            continue
        ents = [labels[j] for j in local]
        names = list(dict.fromkeys(e.text.strip() for e in ents))
        warnings = [*conflicts]
        if not names:
            warnings.append("房间边界缺少名称")
        if len(names) > 1:
            warnings.append("房间边界内有多个名称")
        anchor = polygon.representative_point()
        point = ents[0].point if len(names) == 1 else (anchor.x, anchor.y)
        paths = [tuple(polygon.exterior.coords), *(tuple(h.coords) for h in polygon.interiors)]
        room = room_row(ents[0] if len(names) == 1 else source, point, bounds, len(rooms),
                        "CLOSED_BOUNDARY" if source else "POLYGONIZED_WALL", warnings)
        if len(ents) == 1 and not conflicts:
            labelled_rooms.append((room, ents[0], polygon))
        if extra:
            room["evidence"].update(boundary="ENCLOSED_SPACE", **extra)
            room["confidenceLevel"] = "MEDIUM"
            room["issueMessage"] = "由墙、门窗和柱围合，需对照边界抽查"
        if names:
            room["text"] = " / ".join(names)[:255]
        identity = ("BOUNDARY:" + source.entity_id) if source else (
            ("WALL_LABEL:" + ents[0].entity_id) if len(names) == 1 else str(polygon.normalize().wkb_hex)
        )
        room["key"] = stable_key(identity)
        room["geometry"] = {"type": "Polygon", "coordinates": path_to_geometry(paths, bounds)}
        room["sourceGeometry"] = {"type": "Polygon", "coordinates": paths}
        rooms.append(room)
        if not names:
            room["evidence"]["unlabelledBoundary"] = True
        if len(names) == 1 and not warnings and polygon.contains(Point(point)):
            geometry.append((polygon, room))
        assigned.update(local)
    seen = set()
    for i, label in enumerate(labels):
        key = (label.text, *map(round, percent(label.point, bounds)))
        if i not in assigned and key not in seen:
            rooms.append(room_row(label, label.point, bounds, len(rooms), "LABEL_ONLY", ["尚无可校验的闭合边界"]))
            seen.add(key)
            labelled_rooms.append((rooms[-1], label, None))
    separate = []
    for room, label, polygon in labelled_rooms:
        if label.entity_id in inline:
            room["evidence"]["areaAnnotation"] = inline[label.entity_id]
        else:
            separate.append((room, label, polygon))
    # Explicit area labels on general annotation layers are not room candidates.
    # Also consider those labels without promoting unrelated text to room names.
    layers = {label.layer for _, label, _ in separate}
    seen_ids = {e.entity_id for e, _ in annotations}
    for entity in entities:
        if entity.layer not in layers or not entity.point or not entity.text or entity.entity_id in seen_ids:
            continue
        text = entity.text.strip()
        if len(text) <= 80 and not text.isdecimal() and (match := AREA_TEXT.fullmatch(text)):
            annotations.append((entity, bool(match[2] or "面积" in text)))
    attach_areas(separate, annotations)
    if trace is not None:
        trace.update(wallSegments=segments, doorBridges=bridges, rejectedPolygons=dict(excluded),
                     polygonize={"cells": len(cells.geoms), "cuts": len(cuts.geoms),
                                 "dangles": len(dangles.geoms), "invalidRings": len(invalid.geoms)})
    index = RoomIndex(geometry, diagonal)
    # Some architectural drawings place partitions on a stair layer. Long
    # strokes are barriers only, never new polygons or room entities.
    extra = [(a, b) for e in entities if re.search(r"(?:^|-)STAIR$|楼梯", e.layer, re.I)
             and e.kind in {"LINE", "LWPOLYLINE", "POLYLINE"}
             for path in e.paths for a, b in pairwise(path) if math.dist(a, b) > diagonal * .015]
    index.walls = [*segments, *extra[:max(0, MAX_SEGMENTS-len(segments))]]
    return rooms, index


def stable_key(identity):
    return "R-" + hashlib.sha256(identity.encode()).hexdigest()[:20]


def room_row(label, point, bounds, index, method, warnings):
    text = label.text.strip()[:128] if label and label.text else ""
    kind = next((kind for kind, pattern in SPACE_TYPES if re.search(pattern, text, re.I)), "NORMAL_ROOM" if text else "UNKNOWN")
    explicit_code = re.fullmatch(r"(\d{2,4}[A-Z]?)室", text)
    return {
        "key": stable_key("LABEL:" + label.entity_id) if label else stable_key(f"POINT:{point}"), "code": explicit_code[1] if explicit_code else f"R{index + 1:04}",
        "name": text or "待命名空间", "text": text, "handle": label.handle if label else None,
        "roomType": "WIRING" if kind in WIRING else "NORMAL", "spaceType": kind,
        "issueMessage": "；".join(warnings) or None, **position(point, bounds),
        **proof("LOW" if method == "LABEL_ONLY" else "UNKNOWN" if warnings else "HIGH",
                {"boundary": method, "name": "ENCLOSED_LABEL" if text and method != "LABEL_ONLY" else method},
                [label] if label else [], warnings),
    }


class RoomIndex:
    def __init__(self, pairs, diagonal):
        self.tree = STRtree([pair[0] for pair in pairs])
        self.pairs = pairs
        self.walls = []
        self.near = diagonal * .00045

    def locate(self, xy, direction=None, leader=None):
        point = Point(xy)
        near = [self.pairs[i] for i in self.tree.query(point, predicate="dwithin", distance=self.near)]
        if len(near) == 1 and near[0][0].contains(point) and near[0][0].boundary.distance(point) > self.near:
            return near[0][1]["key"], "POINT_IN_POLYGON"
        # Direction and leaders are clues only. Never place a symbol across a wall.
        for evidence, probe in (("LEADER_IN_POLYGON", leader), ("ORIENTATION_IN_POLYGON", direction)):
            if probe is None:
                continue
            inside = [row["key"] for geometry, row in near if geometry.contains(Point(probe))]
            if len(inside) == 1:
                return None, "REVIEW_" + evidence
        return None, "AMBIGUOUS_BOUNDARY" if near else "NO_CONTAINING_ROOM"


def partition_clues(rows, diagonal):
    """Recognise repeated parallel stroke pairs on mislabelled background layers.
    They can veto a shortcut but never generate candidates or change CAD visibility.
    """
    groups = {}
    for e in rows:
        if e.kind != "LINE" or not e.parent_id or not e.paths:
            continue
        a, b = e.paths[0]
        if math.dist(a, b) < diagonal*.025:
            continue
        for axis in (0, 1):
            if abs(a[axis]-b[axis]) < diagonal*.00001:
                low, high = sorted((a[1-axis], b[1-axis]))
                group = groups.setdefault((e.layer, e.parent_id, axis), [])
                group.append((a[axis], low, high))
    barriers = []
    for (_, _, axis), strokes in groups.items():
        centers = []
        strokes.sort()
        for (x, y, end), (xx, yy, stop) in pairwise(strokes):
            if not diagonal*.00025 < xx-x < diagonal*.003:
                continue
            if min(end, stop)-max(y, yy) < .8*max(end-y, stop-yy):
                continue
            mid = (x+xx)/2
            centers.append(tuple((mid, v) if axis == 0 else (v, mid) for v in (max(y, yy), min(end, stop))))
        if len(centers) >= 4:
            barriers.extend(centers)
    return barriers[:MAX_SEGMENTS]


def suggest_anchors(rooms, points, walls, diagonal, unit_code):
    """Local, same-sheet suggestions only. Never manufacture room geometry."""
    mm = {1: 25.4, 2: 304.8, 4: 1., 5: 10., 6: 1000.}.get(unit_code)
    if not mm:
        return
    anchors = []
    for room in rooms:
        name = room["text"]
        if not name or re.search(r"井$|电梯|楼梯| / |排风|引至", name) or "房间边界重叠" in room["warnings"]:
            continue
        if name not in SHORT_SPACES and room["evidence"]["boundary"] == "LABEL_ONLY":
            room["evidence"].update(name="ROOM_ANCHOR", anchorPosition=[room["xPercent"], room["yPercent"]])
            room["issueMessage"] = "房名定位，未推断房间范围"
        anchors.append(room)
    if not anchors or not points:
        return
    coords = [(r["sourceX"], r["sourceY"]) for r in anchors]
    index = cKDTree(coords)
    obstacles = STRtree([LineString(segment) for segment in walls])
    radius = min(12000 / mm, diagonal * .18)
    walking = walking_distances(coords, points, walls, mm)
    for n, point in enumerate(points):
        proof = point["evidence"] = point["evidence"].copy()
        if not point.get("symbolKey") or point.get("roomKey") or proof.get("room") != "NO_CONTAINING_ROOM":
            continue
        xy = (point["sourceX"], point["sourceY"])
        choices = []
        for dist, i in zip(*index.query(xy, k=6, distance_upper_bound=radius)):
            if not math.isfinite(dist):
                continue
            line = LineString([xy, coords[i]])
            # Ignore the mounting surface immediately under the symbol.
            start = line.interpolate(min(180/mm, dist*.25))
            hits = obstacles.query(LineString([start, coords[i]]), predicate="crosses")
            travel = walking[i][n] if i in walking else math.inf
            score = dist * mm + min(4, len(hits))*2400
            if math.isfinite(travel):
                score = .4*dist*mm + .6*travel + min(2, len(hits))*450
            # Use only a template/attribute-backed facing, never generic INSERT rotation.
            facing = proof.get("facing")
            if facing and dist:
                cosine = sum((q-p)*v for p, q, v in zip(xy, coords[i], facing)) / dist
                score += max(0., -cosine) * 1800
            choices.append((float(score), int(i), len(hits), float(dist*mm)))
        if not choices:
            continue
        choices.sort()
        score, i, crossings, distance = choices[0]
        margin = choices[1][0]-score if len(choices)>1 else radius*mm-score
        owner = anchors[i]
        proof.update(anchorName=owner["text"], anchorDistanceMm=round(distance), wallCrossings=crossings,
                     alternativeNames=[anchors[j]["text"] for _, j, _, _ in choices[1:3]])
        walk = walking[i][n] if i in walking else math.inf
        if math.isfinite(walk):
            proof["walkMm"] = round(walk)
        # Ceiling APs often serve an unnamed corridor. A distant room label
        # across a doorway is not sufficient evidence of installation there.
        remote_ap = (point.get("serviceType") == "AP" and
                     (crossings or (distance > 3000 and owner["spaceType"] not in {"PUBLIC_AREA", "CORRIDOR"})))
        if (remote_ap or (crossings and (walk > 10000 or margin < 900)) or margin < 400 or distance > 8500
                or (not math.isfinite(walk) and distance > 5000)):
            proof["room"] = "REVIEW_ANCHOR"
            point["issueMessage"] = "；".join([*point["warnings"], "路径或候选有歧义，请核对房名"])
            continue
        strong = (owner["text"] not in SHORT_SPACES and not crossings and margin >= 1800 and distance <= 4500 and len(walls) > 0
                  and (point.get("serviceType") == "DATA" or distance <= 2700)
                  and math.isfinite(walk) and walk <= distance*1.6 + 200
                  and not proof.get("identifierConflict") and point.get("localId")
                  and proof.get("symbol") in {"NAMED_BLOCK", "BLOCK_TEMPLATE"})
        proof.update(room="ROOM_ANCHOR" if strong else "CHECK_ANCHOR",
                     anchorPosition=[owner["xPercent"], owner["yPercent"]],
                     pointPosition=[point["xPercent"], point["yPercent"]])
        point["roomKey"] = owner["key"]
        point["warnings"] = [w for w in point["warnings"] if w != "房间归属待确认"]
        point["issueMessage"] = "；".join([*point["warnings"], "房名定位建议：" + owner["text"]])


def walking_distances(coords, points, walls, mm):
    """Bounded four-neighbour visibility grid. Never cross rasterized walls."""
    from scipy.sparse import csr_matrix
    from scipy.sparse.csgraph import dijkstra

    if not walls or not coords or not points or len(coords) > 128 or len(points) > 5000:
        return {}
    locations = np.array([*coords, *((p["sourceX"], p["sourceY"]) for p in points)])
    pitch = 160 / mm
    low = locations.min(axis=0) - 3*pitch
    size = (locations.max(axis=0)-low)/pitch
    if size.max() > 550:
        return {}
    width, height = np.ceil(size).astype(int)+4
    mask = np.zeros((height, width), np.uint8)
    lines = np.rint((np.array(walls)-low)/pitch).clip(-1e6, 1e6).astype(np.int32)
    cv2.polylines(mask, list(lines), False, 1, 1)
    ids = np.arange(mask.size).reshape(mask.shape)
    a = np.r_[ids[:-1].ravel(), ids[:, :-1].ravel()]
    b = np.r_[ids[1:].ravel(), ids[:, 1:].ravel()]
    keep = (mask.flat[a] | mask.flat[b]) == 0
    graph = csr_matrix((np.ones(keep.sum()), (a[keep], b[keep])), shape=(mask.size,)*2)
    graph = graph + graph.T
    x, y = np.rint((locations-low)/pitch).astype(int).T
    cells = ids[y, x]
    result = {}
    for i, cell in enumerate(cells[:len(coords)]):
        if not mask.flat[cell]:
            distances = dijkstra(graph, indices=cell, limit=75)
            result[i] = distances[cells[len(coords):]]*160
    return result
