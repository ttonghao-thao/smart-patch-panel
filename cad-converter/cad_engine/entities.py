from __future__ import annotations

import itertools
import math
import re
from collections import Counter
from dataclasses import dataclass, field

import ezdxf
from ezdxf.entities import DXFGraphic
from ezdxf.path import from_hatch, make_path
from ezdxf.tools.text import plain_text
from ezdxf.xclip import XClip
from shapely import Point, Polygon, box

XY = tuple[float, float]
Bounds = tuple[float, float, float, float]
CURVES = frozenset(("ARC", "CIRCLE", "ELLIPSE", "SPLINE"))
PATHS = CURVES | {"LINE", "LWPOLYLINE", "POLYLINE", "SOLID", "TRACE", "3DFACE"}
TEXT = frozenset(("TEXT", "MTEXT", "ATTRIB"))
RENDER_ONLY = frozenset(("DIMENSION", "LEADER", "MLEADER", "MULTILEADER", "WIPEOUT"))
MAX_VERTICES = 32_768


@dataclass(slots=True)
class Entity:
    raw: DXFGraphic
    kind: str
    handle: str
    entity_id: str
    layer: str
    layout: str
    point: XY | None = None
    paths: tuple[tuple[XY, ...], ...] = ()
    bounds: Bounds | None = None
    text: str = ""
    block: str = ""
    block_path: tuple[str, ...] = ()
    parent_id: str | None = None
    owner_point: XY | None = None
    attributes: dict[str, str] = field(default_factory=dict)
    attribute_handles: dict[str, str] = field(default_factory=dict)
    rotation: float = 0.
    scale: tuple[float, float, float] = (1., 1., 1.)

    centered: bool = False

    def reference(self) -> dict:
        return {
            "entityId": self.entity_id, "sourceHandle": self.handle, "entityType": self.kind,
            "layout": self.layout, "layer": self.layer, "blockName": self.block or None,
            "blockPath": self.block_path, "parentId": self.parent_id, "position": self.point,
            "rotation": self.rotation, "scale": self.scale, "attributes": self.attributes,
        }


def xy(point) -> XY:
    return float(point[0]), float(point[1])


def valid(point: XY) -> bool:
    return all(math.isfinite(n) and abs(n) < 1e13 for n in point)


def path_vertices(path) -> tuple[XY, ...]:
    if not len(path):
        return ()
    if not path.has_curves:
        values = tuple(xy(p) for p in itertools.islice(path.control_vertices(), MAX_VERTICES + 1))
    else:
        control = path.bbox()
        distance = max(control.size.magnitude * 0.001, 1e-7)
        values = tuple(xy(p) for p in itertools.islice(path.flattening(distance, segments=4), MAX_VERTICES + 1))
    if len(values) > MAX_VERTICES:
        raise ValueError("单个图元几何顶点超过限制")
    return values if all(map(valid, values)) else ()


def geometry(entity: DXFGraphic) -> tuple[tuple[XY, ...], ...]:
    kind = entity.dxftype()
    if kind == "LINE":
        a, b = xy(entity.dxf.start), xy(entity.dxf.end)
        return ((a, b),) if a != b and valid(a) and valid(b) else ()
    if kind in PATHS:
        return (points,) if (points := path_vertices(make_path(entity))) else ()
    if kind == "HATCH":
        return tuple(v for p in from_hatch(entity) if (v := path_vertices(p)))
    if kind == "LEADER":
        values = tuple(xy(v) for v in entity.vertices)
        return (values,) if len(values) > 1 and all(map(valid, values)) else ()
    return ()


def extent(paths: tuple[tuple[XY, ...], ...]) -> Bounds | None:
    if not paths:
        return None
    if len(paths) == 1 and len(paths[0]) == 2:
        a, b = paths[0]
        return min(a[0], b[0]), min(a[1], b[1]), max(a[0], b[0]), max(a[1], b[1])
    xs, ys = zip(*itertools.chain.from_iterable(paths))
    return min(xs), min(ys), max(xs), max(ys)


def source_handle(entity: DXFGraphic, fallback: str) -> str:
    return entity.dxf.handle or (entity.origin_of_copy and entity.origin_of_copy.dxf.handle) or fallback


def plain(entity: DXFGraphic) -> str:
    if entity.dxftype() == "MTEXT":
        value = entity.plain_text()
    elif entity.dxftype() == "ATTRIB" and entity.has_embedded_mtext_entity:
        value = entity.plain_mtext()
    else:
        value = plain_text(entity.dxf.text)
    value = re.sub(r"\\U\+([0-9A-Fa-f]{4})", lambda match: chr(int(match[1], 16)), value)
    return "".join(c if c.isprintable() or c in "\n\t" else " " for c in value).strip()[:2048]


def origin(entity: DXFGraphic) -> XY:
    return xy(entity.ocs().to_wcs(entity.dxf.insert))


class Drawing:
    def __init__(self, doc, max_depth: int, max_entities: int):
        self.doc = doc
        self.max_depth = max_depth
        self.max_entities = max_entities
        self.expanded = 0
        self.unsupported: Counter[str] = Counter()
        self.coverage: Counter[str] = Counter()
        self.layouts: dict[str, list[Entity]] = {}

    def read(self, layout, roots=None):
        result: list[Entity] = []
        for i, raw in enumerate(layout):
            if isinstance(raw, DXFGraphic) and (roots is None or source_handle(raw, str(i)) in roots):
                self.expand(raw, layout.name, result, (), (), None, "0", str(i))
        self.layouts[layout.name] = result

    def expand(self, raw, layout, result, blocks, parents, owner_point, inherited_layer, fallback, clip=None):
        self.expanded += 1
        if self.expanded > self.max_entities:
            raise ValueError("展开图元超出限制，请按楼层或专业拆分")
        kind = raw.dxftype()
        handle = source_handle(raw, fallback)
        path = (*parents, handle)
        entity_id = "/".join(path)
        layer = raw.dxf.layer if raw.dxf.layer != "0" else inherited_layer
        if raw.dxf.get("invisible", 0) or kind == "ATTDEF":
            return
        if kind == "INSERT":
            name = raw.dxf.name
            key = name.casefold()
            if key in blocks or len(blocks) >= self.max_depth:
                self.unsupported["BLOCK_RECURSION"] += 1
                return
            if not raw.block():
                self.unsupported["EMPTY_OR_MISSING_BLOCK"] += 1
            if raw.mcount > self.max_entities - self.expanded:
                raise ValueError("阵列块实例超出限制")
            for index, insert in enumerate(raw.multi_insert() if raw.mcount > 1 else (raw,)):
                instance_clip = clip
                if index:
                    self.expanded += 1
                insert_id = f"{entity_id}:{index}" if raw.mcount > 1 else entity_id
                point = origin(insert)
                if not valid(point):
                    self.unsupported["INVALID_COORDINATE"] += 1
                    continue
                try:
                    xclip = XClip(insert)
                    if xclip.has_clipping_path and xclip.is_clipping_enabled:
                        clipping_path = xclip.get_wcs_clipping_path()
                        if clipping_path.is_inverted_clip:
                            self.unsupported["XCLIP_INVERTED"] += 1
                        else:
                            polygon = Polygon([xy(v) for v in clipping_path.vertices])
                            if polygon.is_valid:
                                instance_clip = clip.intersection(polygon) if clip is not None else polygon
                except (ValueError, ezdxf.DXFError):
                    self.unsupported["XCLIP_INVALID"] += 1
                block_path = (*blocks, key)
                attrs = {a.dxf.tag.upper(): plain(a) for a in insert.attribs if a.is_alive}
                refs = {a.dxf.tag.upper(): source_handle(a, f"attribute-{i}") for i, a in enumerate(insert.attribs) if a.is_alive}
                start = len(result)
                if instance_clip is None or instance_clip.covers(Point(point)):
                    result.append(Entity(insert, kind, handle, insert_id, layer, layout, point,
                                         bounds=(*point, *point), block=name, block_path=block_path,
                                         parent_id="/".join(parents) or None, attributes=attrs,
                                         attribute_handles=refs, rotation=insert.dxf.rotation,
                                         scale=(insert.dxf.xscale, insert.dxf.yscale, insert.dxf.zscale)))
                    self.coverage[kind] += 1
                for i, child in enumerate(insert.attribs):
                    if child.is_alive:
                        self.expand(child, layout, result, block_path, (insert_id,), point, layer, f"attribute-{i}", instance_clip)
                for i, child in enumerate(insert.virtual_entities(skipped_entity_callback=self.skipped)):
                    self.expand(child, layout, result, block_path, (insert_id,), point, layer, str(i), instance_clip)
                # A library block may have a base point far outside its visible symbol.
                # Re-anchor only compact, marked symbols, never a whole background or an attribute block.
                if not attrs and 2 <= len(result)-start <= 48 and result[start].entity_id == insert_id:
                    parts = result[start+1:]
                    marks = [e for e in parts if e.text.strip().upper() in {"AP", "D", "2D", "C", "EL", "KP"}]
                    strokes = [e.bounds for e in parts if e.paths and e.bounds]
                    if len(marks) == 1 and strokes and all(e.parent_id == insert_id for e in parts):
                        xs, ys, xe, ye = zip(*strokes)
                        lo, hi = (min(xs), min(ys)), (max(xe), max(ye))
                        center = ((lo[0]+hi[0])/2, (lo[1]+hi[1])/2)
                        span = math.dist(lo, hi)
                        if span and math.dist(center, marks[0].point) <= span and math.dist(center, point) > 3*span:
                            result[start].centered = True
                            result[start].point = center
                            result[start].bounds = (*lo, *hi)
                            for child in parts:
                                child.owner_point = center
            return
        try:
            paths = geometry(raw)
            text = plain(raw) if kind in TEXT else ""
            point = origin(raw) if kind in TEXT else xy(raw.dxf.location) if kind == "POINT" else None
            if point is not None and (not valid(point) or (clip is not None and not clip.covers(Point(point)))):
                return
            bounds = extent(paths) or ((*point, *point) if point is not None else None)
            if bounds is None and kind not in RENDER_ONLY:
                if kind not in {"VIEWPORT", "ATTDEF"}:
                    self.unsupported[kind] += 1
                return
            if clip is not None and bounds is not None and not clip.envelope.intersects(
                Point(bounds[:2]) if bounds[:2] == bounds[2:] else
                box(*bounds)
            ):
                return
            rotation = raw.dxf.get("rotation", 0.0) if kind in {"TEXT", "ATTRIB"} else raw.get_rotation() if kind == "MTEXT" else 0.
            result.append(Entity(raw, kind, handle, entity_id, layer, layout, point, paths,
                                 bounds, text, block_path=blocks, parent_id="/".join(parents) or None,
                                 owner_point=owner_point if kind == "ATTRIB" else None, rotation=rotation))
            self.coverage[kind] += 1
        except (ezdxf.DXFError, TypeError, AttributeError, ZeroDivisionError, ValueError):
            self.unsupported[kind] += 1

    def skipped(self, entity, reason):
        self.unsupported[f"BLOCK_TRANSFORM:{entity.dxftype()}"] += 1
