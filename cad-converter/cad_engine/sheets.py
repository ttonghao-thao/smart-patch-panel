from __future__ import annotations

import hashlib
import math
import re
from collections import Counter, defaultdict
from dataclasses import dataclass, field

import numpy as np
from scipy.spatial import cKDTree
import shapely
from shapely import STRtree, box

from .contracts import LAYER_TYPES, Region
from .entities import Bounds, Entity, XY, TEXT

TITLE_RE = re.compile(
    r"(?P<floor>(?:地下|负)?[一二三四五六七八九十百零0-9]+(?:[~～至\-—][一二三四五六七八九十百零0-9]+)?(?:夹层|层|F)|"
    r"B\d+(?:层|F)?|屋面|屋顶|夹层|标准层).*?(?:平面图|布置图|图)$", re.I
)
NON_PLANS = ("SYSTEM_DIAGRAM", "DETAIL")
DISCIPLINES = (
    (r"系统图|拓扑|原理图|SYSTEM.?DIAGRAM|SCHEMATIC", "SYSTEM_DIAGRAM"),
    (r"立面|详图|大样|DETAIL|ELEVATION", "DETAIL"),
    (r"桥架|管线|CABLE.?TRAY|CONDUIT", "CABLE_TRAY"),
    (r"监控|门禁|安防|SECURITY|CCTV", "SECURITY"),
    (r"综合布线|弱电|信息点|WEAK.?CURRENT|CABLING", "WEAK_CURRENT"),
    (r"机房|配线间|SERVER.?ROOM", "SERVER_ROOM"),
    (r"网络|NETWORK", "NETWORK"),
    (r"结构|STRUCTUR", "STRUCTURE"),
    (r"建筑|ARCHITECT", "ARCHITECTURE"),
)
LAYER_PATTERNS = (
    (r"图例|LEGEND|材料表|设备表|TITLE.?BLOCK|图签|图框|设计说明", "LEGEND"),
    (r"尺寸|(?:^|[-_])DIM(?:ENSION)?(?:$|[-_])", "DIMENSION"),
    (r"房间名称|房间编号|房间名|房名|ROOM[-_ ]?(?:LABEL|NAME|TAG|BOUNDARY)|SPACE[-_]?", "ROOM_LABEL"),
    (r"隔断|墙|WALL|PARTITION|TPTN", "WALL"),
    (r"门禁|ACCESS.?CONTROL", "ACCESS_CONTROL"),
    (r"门窗|窗|WINDOW|(?:^|[-_])WIN(?:$|[-_])", "WINDOW"),
    (r"门|DOOR", "DOOR"),
    (r"轴网|轴线|(?:^|[-_])(?:GRID|AXIS)(?:$|[-_])", "AXIS"),
    (r"柱|COLU(?:MN)?", "COLUMN"),
    (r"桥架|线槽|TRAY", "CABLE_TRAY"),
    (r"管线|线管|CONDUIT", "CONDUIT"),
    (r"机柜|RACK|CABINET", "CABINET"),
    (r"摄像|监控|安防|CAMERA|CCTV", "CAMERA"),
    (r"无线|WLAN|(?:^|[-_])AP(?:$|[-_])|WIFI", "AP"),
    (r"电话|语音|VOICE|TEL", "VOICE_POINT"),
    (r"网络插座|数据点|DATA.?POINT|DATA.?SOCKET|D-SOCKET|D-NET|RJ45|信息点", "DATA_POINT"),
    (r"家具|FURN|送风|排风|DUCT|洁具|防水|DEFPOINTS", "IGNORE"),
    (r"文字|标注|TEXT|ANNO|NOTE", "ANNOTATION"),
)
EXCLUSION = re.compile(r"^(?:图\s*例|(?:主要)?(?:设备|材料)表|(?:系统)?设计说明|LEGEND|BILL OF MATERIALS|NOTES)", re.I)
BOUNDS_KEYS = ("minX", "minY", "maxX", "maxY")


def bounds_dict(bounds: Bounds) -> dict:
    return dict(zip(BOUNDS_KEYS, bounds))


def size(bounds: Bounds) -> float:
    return math.hypot(bounds[2] - bounds[0], bounds[3] - bounds[1])


def area(b) -> float:
    return (b[2] - b[0]) * (b[3] - b[1])


def covers(bounds, point) -> bool:
    x, y = point
    return bounds[0] <= x <= bounds[2] and bounds[1] <= y <= bounds[3]


def percent(point, bounds: Bounds) -> list[float]:
    return [round((point[0] - bounds[0]) / (bounds[2] - bounds[0]) * 100, 4),
            round((bounds[3] - point[1]) / (bounds[3] - bounds[1]) * 100, 4)]


def profession(title: str) -> str:
    return next((kind for pattern, kind in DISCIPLINES if re.search(pattern, title, re.I)), "UNKNOWN")


def chinese_number(label: str) -> int | None:
    if re.fullmatch(r"B\d+(?:层|F)?", label, re.I):
        return -int(re.sub(r"\D", "", label))
    negative = label.startswith(("地下", "负"))
    value = re.sub(r"^(?:地下|负)|(?:层|F)$", "", label, flags=re.I)
    if value.isdigit():
        number = int(value)
    else:
        digits = dict(zip("零一二三四五六七八九", range(10)))
        if "十" in value and value.count("十") == 1 and "百" not in value:
            left, right = value.split("十")
            number = digits.get(left, 1) * 10 + digits.get(right, 0)
        else:
            number = digits.get(value)
    return -number if negative and number is not None else number


def title_text(value: str) -> str:
    return re.sub(r"\s+", "", value).replace("層", "层").replace("監", "监").replace("圖", "图")


def extent_of(entities: list[Entity]) -> Bounds | None:
    bounds = [e.bounds for e in entities if e.bounds is not None]
    if not bounds:
        return None
    x, y = min(r[0] for r in bounds), min(r[1] for r in bounds)
    xx, yy = max(r[2] for r in bounds), max(r[3] for r in bounds)
    pad = max((xx - x) * 0.01, (yy - y) * 0.01, 0.001)
    return x - pad, y - pad, xx + pad, yy + pad


@dataclass(slots=True)
class Sheet:
    title: str
    layout: str
    bounds: Bounds
    floor_label: str
    floor_no: int | None
    method: str
    professional: str
    floor_range: list[int] = field(default_factory=list)
    viewport: str | None = None
    key: str = ""
    primary: bool = False

    def __post_init__(self):
        value = f"{self.layout}|{self.viewport}|{self.bounds}|{self.floor_label}"
        self.key = "S-" + hashlib.sha256(value.encode()).hexdigest()[:20]

    @property
    def floor_key(self):
        if self.floor_no is not None:
            return f"B{-self.floor_no}" if self.floor_no < 0 else f"F{self.floor_no}"
        if self.floor_range:
            return f"STANDARD-{self.floor_range[0]}-{self.floor_range[-1]}"
        return self.floor_label or "UNKNOWN"

    def result(self) -> dict:
        return {
            "key": self.key, "title": self.title[:255], "layout": self.layout, "viewportHandle": self.viewport,
            "floorLabel": self.floor_label[:64], "floorKey": self.floor_key[:64], "floorCode": self.floor_key,
            "floorName": self.floor_label or "待补楼层", "floorNo": self.floor_no, "floorRange": self.floor_range,
            "displayOrder": self.floor_no if self.floor_no is not None else 999,
            "professionalType": self.professional, "bounds": bounds_dict(self.bounds), "primary": self.primary,
            "isPlan": self.professional not in NON_PLANS, "sheetEvidence": self.method,
        }


def as_sheet(title: str, layout: str, bounds: Bounds, method: str, floor_no=None, viewport=None) -> Sheet:
    trimmed = title_text(title)
    match = TITLE_RE.search(trimmed)
    label = match["floor"] if match else trimmed if len(trimmed) <= 20 and chinese_number(trimmed) is not None else ""
    split = re.split(r"[~～至\-—]", label)
    lo, hi = (tuple(chinese_number(part) for part in split) if len(split) == 2 else (None, None))
    floor_range = [lo, hi] if lo is not None and hi is not None and lo <= hi else []
    if floor_no is None and len(split) == 1:
        floor_no = chinese_number(label)
    if floor_no is not None:
        label = f"地下{-floor_no}层" if floor_no < 0 else f"{floor_no}层"
    return Sheet(title, layout, bounds, label, floor_no, method, profession(title), floor_range, viewport)


def layer_inventory(drawing, profiles) -> list[dict]:
    counts = defaultdict(Counter)
    hints = defaultdict(Counter)
    for entities in drawing.layouts.values():
        for ent in entities:
            counts[ent.layer][ent.kind] += 1
            if ent.block:
                hints[ent.layer][ent.block] += 1
            if ent.text:
                label = ent.text.strip()
                if EXCLUSION.match(label):
                    hints[ent.layer]["LEGEND"] += 1
                if re.fullmatch(r"D[-_]?\d+", label, re.I):
                    hints[ent.layer]["DATA_SOCKET"] += 1
    overrides = {p.get("layerName"): p for p in profiles if p.get("category") in LAYER_TYPES}
    layers = []
    for name, counter in sorted(counts.items()):
        category = next((c for expression, c in LAYER_PATTERNS if re.search(expression, name, re.I)), "UNKNOWN")
        evidence = "LAYER_NAME" if category != "UNKNOWN" else "ENTITY_DISTRIBUTION"
        if category == "UNKNOWN":
            total = sum(counter.values())
            hint_map = hints[name]
            if counter["DIMENSION"] > total / 2:
                category = "DIMENSION"
            elif hint_map["DATA_SOCKET"] >= max(2, total * .4):
                category, evidence = "DATA_POINT", "LABEL_DISTRIBUTION"
            elif sum(counter[k] for k in TEXT) > total * .8:
                category = "ANNOTATION"
            elif any(re.search(r"CABINET|RACK|机柜", b, re.I) and n >= total * .3 for b, n in hint_map.items()):
                category, evidence = "CABINET", "BLOCK_DISTRIBUTION"
        profile = overrides.get(name)
        if profile:
            category, evidence = profile["category"], "PROFILE"
        layer = drawing.doc.layers.get(name) if name in drawing.doc.layers else None
        layers.append({
            "name": name, "entityCount": sum(counter.values()), "entityTypes": dict(counter),
            "category": category, "evidence": evidence, "visible": (
                bool(profile.get("visible", True)) if profile else not (layer and (layer.is_off() or layer.is_frozen()))
            ), "selected": bool(profile.get("selected", True)) if profile else category != "IGNORE",
        })
    return layers


class SpatialSheetIndex:
    def __init__(self, entities):
        self.entities = [e for e in entities if e.bounds is not None]
        self.index = STRtree(shapely.box(*zip(*(e.bounds for e in self.entities))) if self.entities else [])

    def query(self, bounds):
        return [self.entities[i] for i in sorted(self.index.query(box(*bounds)))]


def frame_candidates(entities) -> list[Bounds]:
    frames = set()
    edges = defaultdict(set)
    for ent in entities:
        for points in ent.paths:
            if len(points) in (4, 5) and points[0] == points[-1] and ent.bounds and area(ent.bounds) > 0:
                xs, ys = (set(round(c, 3) for c in axis) for axis in zip(*points))
                if len(xs) == 2 and len(ys) == 2:
                    frames.add(ent.bounds)
            if ent.kind == "LINE" and len(points) == 2:
                a, b = [tuple(round(n, 3) for n in p) for p in points]
                if a != b and (a[0] == b[0] or a[1] == b[1]):
                    edges[a].add(b)
                    edges[b].add(a)
    for (x, y), neighbors in edges.items():
        right = [b for b in neighbors if b[0] > x and b[1] == y]
        above = [a for a in neighbors if a[0] == x and a[1] > y]
        for b in right[:64]:
            for d in above[:64]:
                c = b[0], d[1]
                if c in edges[b] and c in edges[d]:
                    frames.add((x, y, *c))
    if not frames:
        return []
    ordered = sorted(frames, key=lambda b: (-area(b), b))
    distinct = []
    for candidate in ordered:
        if area(candidate) < area(ordered[0]) * .006 or len(distinct) >= 180:
            break
        if not any(math.dist(candidate, b) < max(size(b) * .000002, .002) for b in distinct):
            distinct.append(candidate)
    return distinct


def title_entities(entities):
    titles = []
    for e in entities:
        if not e.point or not e.text:
            continue
        value = title_text(e.text)
        if (TITLE_RE.search(value) or profession(value) in NON_PLANS) and len(value) < 100:
            priority = 0 if e.kind == "ATTRIB" or any(re.search(r"TITLE|图签|图框", s, re.I) for s in e.block_path) else 1
            titles.append((priority, value, e.point))
    return sorted(set(titles), key=lambda row: (row[0], row[2], row[1]))


def clustered_extent(title, index, default, near_title):
    # Group nearby geometry by a title-scaled neighborhood when no closed frame is available.
    distance = min(size(default) * .22, near_title * .48)
    if distance <= 0:
        return default
    x, y = title
    neighborhood = index.query((x - distance, y - distance, x + distance, y + distance))
    return extent_of(neighborhood) if len(neighborhood) >= 10 else None


def discover(drawing, regions: list[Region], indexes) -> list[Sheet]:
    if regions:
        if any(region.layout not in indexes for region in regions):
            raise ValueError("指定图纸区域的布局不存在")
        sheets = [as_sheet(r.title, r.layout, (r.minX, r.minY, r.maxX, r.maxY), "MANUAL_REGION", r.floorNo)
                  for r in regions]
    else:
        sheets = []
        viewport_bounds = []
        for layout in drawing.doc.layouts:
            if layout.is_modelspace:
                continue
            annotations = title_entities(drawing.layouts[layout.name])
            for viewport in layout.query("VIEWPORT"):
                if viewport.dxf.id <= 1 or viewport.dxf.status < 0:
                    continue
                try:
                    bounds = viewport.get_modelspace_limits()
                except (ValueError, ZeroDivisionError):
                    continue
                if not all(map(math.isfinite, bounds)) or area(bounds) <= 0:
                    continue
                model_titles = title_entities(indexes["Model"].query(bounds))
                title = (annotations or model_titles or [(0, layout.name, (0, 0))])[0][1]
                sheets.append(as_sheet(title, "Model", bounds, "PAPER_VIEWPORT", viewport=viewport.dxf.handle))
                viewport_bounds.append(bounds)
            if not list(layout.query("VIEWPORT[id>1]")) and annotations:
                bounds = extent_of(drawing.layouts[layout.name])
                if bounds:
                    sheets.append(as_sheet(annotations[0][1], layout.name, bounds, "PAPER_LAYOUT"))
        model = drawing.layouts["Model"]
        default = extent_of(model)
        if default:
            frames = frame_candidates(model)
            titles = [t for t in title_entities(model) if not any(covers(b, t[2]) for b in viewport_bounds)]
            ownership = {b: {t[2] for t in titles if covers(b, t[2])} for b in frames}
            seen = set(viewport_bounds)
            tree = cKDTree([t[2] for t in titles]) if len(titles) > 1 else None
            for _, title, point in titles:
                containing = [b for b in frames if point in ownership[b]]
                isolated = [b for b in containing if len(ownership[b]) == 1]
                frame = max(isolated, key=area) if isolated else min(containing, key=area, default=None)
                method = "FRAME_AND_TITLE"
                if frame is None:
                    nearest = tree.query(point, k=2)[0][1] if tree else size(default)
                    frame = clustered_extent(point, indexes["Model"], default, nearest)
                    method = "TITLE_LOCAL_EXTENT"
                if frame is None and len(titles) == 1:
                    frame = default
                if frame and frame not in seen:
                    sheets.append(as_sheet(title, "Model", frame, method))
                    seen.add(frame)
            if not sheets:
                primary_frames = [b for b in frames if area(b) >= area(frames[0]) * .15] if frames else []
                for b in primary_frames[:16] or [default]:
                    sheets.append(as_sheet("未识别楼层", "Model", b, "FRAME_ONLY" if primary_frames else "DRAWING_EXTENT"))
    if not sheets:
        raise ValueError("图纸没有可用的图元范围")
    unique = {s.key: s for s in sheets}
    if len(unique) > 80:
        raise ValueError("识别图纸区域超过 80 个，请拆分原始图纸")
    by_floor = defaultdict(list)
    for sheet in unique.values():
        by_floor[sheet.floor_key].append(sheet)
    for group in by_floor.values():
        plans = [s for s in group if s.professional not in NON_PLANS]
        if plans:
            priority = {"WEAK_CURRENT": 0, "ARCHITECTURE": 1, "SERVER_ROOM": 2, "SECURITY": 3}
            min(plans, key=lambda s: priority.get(s.professional, 4)).primary = True
    return sorted(unique.values(), key=lambda s: (s.floor_no is None, s.floor_no or 0, not s.primary, s.key))
