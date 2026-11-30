#!/usr/bin/env python3
"""Stateless ASCII DXF parser for building-scoped multi-floor imports.

The converter never writes business data. It discovers sheets, renders SVG
artifacts, and returns review candidates to the Spring service.
"""

from __future__ import annotations

import argparse
import html
import json
import logging
import math
import os
import re
import subprocess
import sys
import tempfile
import threading
import traceback
from collections import Counter, defaultdict
from dataclasses import dataclass
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any, Iterable


LOGGER = logging.getLogger(__name__)
TITLE_RE = re.compile(
    r"(?P<floor>(?:地下|负)?[一二三四五六七八九十百0-9]+(?:[~～至\-][一二三四五六七八九十百0-9]+)?(?:层|F)|B\d+(?:层|F)?|屋面|屋顶|标准层).*?(?:平面图|布置图|图)$",
    re.IGNORECASE,
)
POINT_RE = re.compile(r"^(?P<prefix>D|AP|JK|MJ)[-_]?(?P<number>\d+)$", re.IGNORECASE)
VOICE_RE = re.compile(r"^(?:电话|TEL|T)[-_]?(?P<number>\d+)$", re.IGNORECASE)
ROOM_KEYWORDS = (
    "办公室", "会议室", "机房", "值班室", "配电间", "弱电间", "设备间", "库房", "储藏",
    "档案", "财务", "主任", "院长", "护士", "病房", "诊室", "治疗室", "卫生间", "大厅",
    "走廊", "电梯", "楼梯", "前室", "休息室", "接待室", "教室", "实验室", "控制室", "监控室",
)
PROFESSION_TYPES = {"弱电": "WEAK_CURRENT", "综合布线": "WEAK_CURRENT", "监控": "SECURITY", "门禁": "SECURITY"}
SERVICE_TYPES = {"D": "DATA", "AP": "AP", "JK": "SURVEILLANCE", "MJ": "ACCESS_CONTROL"}
UNIT_NAMES = {0: "UNITLESS", 1: "INCH", 2: "FOOT", 4: "MILLIMETER", 5: "CENTIMETER", 6: "METER"}


@dataclass(frozen=True)
class Transform:
    a: float = 1.0
    b: float = 0.0
    c: float = 0.0
    d: float = 1.0
    tx: float = 0.0
    ty: float = 0.0

    def point(self, x: float, y: float) -> tuple[float, float]:
        return self.a * x + self.c * y + self.tx, self.b * x + self.d * y + self.ty

    def combine(self, other: "Transform") -> "Transform":
        return Transform(
            self.a * other.a + self.c * other.b,
            self.b * other.a + self.d * other.b,
            self.a * other.c + self.c * other.d,
            self.b * other.c + self.d * other.d,
            self.a * other.tx + self.c * other.ty + self.tx,
            self.b * other.tx + self.d * other.ty + self.ty,
        )


@dataclass
class Entity:
    kind: str
    pairs: list[tuple[int, str]]

    def first(self, code: int, default: str = "") -> str:
        for item_code, value in self.pairs:
            if item_code == code:
                return value
        return default

    def values(self, code: int) -> list[str]:
        return [value for item_code, value in self.pairs if item_code == code]

    def number(self, code: int, default: float = 0.0) -> float:
        try:
            return float(self.first(code, str(default)))
        except ValueError:
            return default

    @property
    def layer(self) -> str:
        return self.first(8, "0")

    @property
    def handle(self) -> str:
        return self.first(5, "")


def decode_dxf(path: Path) -> str:
    data = path.read_bytes()
    for encoding in ("utf-8-sig", "gb18030", "cp1252"):
        try:
            return data.decode(encoding)
        except UnicodeDecodeError:
            continue
    return data.decode("latin-1", errors="replace")


def pairs(text: str) -> list[tuple[int, str]]:
    lines = text.replace("\r\n", "\n").replace("\r", "\n").split("\n")
    result: list[tuple[int, str]] = []
    for index in range(0, len(lines) - 1, 2):
        try:
            result.append((int(lines[index].strip()), lines[index + 1].rstrip()))
        except ValueError:
            continue
    return result


def entities(section_pairs: list[tuple[int, str]]) -> list[Entity]:
    result: list[Entity] = []
    current_kind: str | None = None
    current: list[tuple[int, str]] = []
    for pair in section_pairs:
        code, value = pair
        if code == 0:
            if current_kind is not None:
                result.append(Entity(current_kind, current))
            current_kind = value.strip().upper()
            current = []
        elif current_kind is not None:
            current.append(pair)
    if current_kind is not None:
        result.append(Entity(current_kind, current))
    return result


def split_sections(all_pairs: list[tuple[int, str]]) -> dict[str, list[tuple[int, str]]]:
    sections: dict[str, list[tuple[int, str]]] = defaultdict(list)
    current: str | None = None
    index = 0
    while index < len(all_pairs):
        pair = all_pairs[index]
        code, value = pair
        if code == 0 and value.strip().upper() == "SECTION" and index + 1 < len(all_pairs):
            next_code, name = all_pairs[index + 1]
            if next_code == 2:
                name = name.strip().upper()
                current = name if name in ("HEADER", "BLOCKS", "ENTITIES") else None
                index += 2
                continue
        if code == 0 and value.strip().upper() == "ENDSEC":
            current = None
        elif current:
            sections[current].append(pair)
        index += 1
    return sections


def header_value(section: list[tuple[int, str]], variable: str) -> str | None:
    for index, (code, value) in enumerate(section):
        if code == 9 and value.strip() == variable:
            for next_code, next_value in section[index + 1:index + 8]:
                if next_code in (1, 2, 3, 70, 280):
                    return next_value.strip()
    return None


def parse_blocks(section: list[tuple[int, str]]) -> dict[str, tuple[tuple[float, float], list[Entity]]]:
    result: dict[str, tuple[tuple[float, float], list[Entity]]] = {}
    block_entities = entities(section)
    current_name: str | None = None
    base = (0.0, 0.0)
    content: list[Entity] = []
    for entity in block_entities:
        if entity.kind == "BLOCK":
            current_name = entity.first(2) or entity.first(3)
            base = (entity.number(10), entity.number(20))
            content = []
        elif entity.kind == "ENDBLK":
            if current_name:
                result[current_name] = (base, content)
            current_name = None
        elif current_name:
            content.append(entity)
    return result


def insert_transform(entity: Entity, base: tuple[float, float]) -> Transform:
    sx = entity.number(41, 1.0)
    sy = entity.number(42, 1.0)
    angle = math.radians(entity.number(50, 0.0))
    cos_a, sin_a = math.cos(angle), math.sin(angle)
    x, y = entity.number(10), entity.number(20)
    bx, by = base
    return Transform(
        a=cos_a * sx,
        b=sin_a * sx,
        c=-sin_a * sy,
        d=cos_a * sy,
        tx=x - cos_a * sx * bx + sin_a * sy * by,
        ty=y - sin_a * sx * bx - cos_a * sy * by,
    )


def clean_text(value: str) -> str:
    value = re.sub(r"\\U\+([0-9A-Fa-f]{4})", lambda match: chr(int(match.group(1), 16)), value)
    value = re.sub(r"\\[A-Za-z][^;]*;", "", value)
    value = value.replace("\\P", " ").replace("{", "").replace("}", "")
    return re.sub(r"\s+", "", value).strip()


def primitive(entity: Entity, transform: Transform) -> dict[str, Any] | None:
    common = {"layer": entity.layer, "handle": entity.handle, "entityType": entity.kind}
    if entity.kind == "LINE":
        return common | {"kind": "line", "points": [transform.point(entity.number(10), entity.number(20)), transform.point(entity.number(11), entity.number(21))]}
    if entity.kind == "LWPOLYLINE":
        xs, ys = entity.values(10), entity.values(20)
        count = min(len(xs), len(ys))
        points_value = [transform.point(float(xs[index]), float(ys[index])) for index in range(count)]
        if not points_value:
            return None
        return common | {"kind": "polyline", "points": points_value, "closed": int(entity.number(70)) & 1 == 1}
    if entity.kind in ("TEXT", "MTEXT", "ATTRIB", "ATTDEF"):
        raw = "".join(entity.values(3)) + entity.first(1)
        text = clean_text(raw)
        if not text:
            return None
        angle = math.radians(entity.number(50))
        direction = (transform.a * math.cos(angle) + transform.c * math.sin(angle), transform.b * math.cos(angle) + transform.d * math.sin(angle))
        height_direction = (-transform.a * math.sin(angle) + transform.c * math.cos(angle), -transform.b * math.sin(angle) + transform.d * math.cos(angle))
        return common | {"kind": "text", "point": transform.point(entity.number(10), entity.number(20)), "text": text, "height": abs(entity.number(40, 2.5)) * math.hypot(*height_direction), "rotation": math.degrees(math.atan2(direction[1], direction[0]))}
    if entity.kind == "POINT":
        return common | {"kind": "point", "point": transform.point(entity.number(10), entity.number(20))}
    if entity.kind in ("CIRCLE", "ARC"):
        start = entity.number(50) if entity.kind == "ARC" else 0.0
        sweep = (entity.number(51) - start) % 360 if entity.kind == "ARC" else 360.0
        steps = max(2, math.ceil(sweep / 3))
        cx, cy, radius = entity.number(10), entity.number(20), entity.number(40)
        vertices = [transform.point(cx + radius * math.cos(math.radians(start + sweep * i / steps)), cy + radius * math.sin(math.radians(start + sweep * i / steps))) for i in range(steps + 1)]
        return common | {"kind": "polyline", "points": vertices, "closed": entity.kind == "CIRCLE"}
    return None


def expand(
    source: Iterable[Entity],
    blocks: dict[str, tuple[tuple[float, float], list[Entity]]],
    transform: Transform = Transform(),
    depth: int = 0,
    path: str = "",
    budget: list[int] | None = None,
) -> list[dict[str, Any]]:
    if budget is None:
        budget = [0]
    if depth > 20:
        raise ValueError("块递归超过 20 层，请检查循环参照")
    result: list[dict[str, Any]] = []
    attribute_origin: tuple[float, float] | None = None
    for index, entity in enumerate(source):
        budget[0] += 1
        if budget[0] > 2_000_000:
            raise ValueError("展开实体超过 200 万，请拆分图纸")
        if entity.kind == "INSERT":
            name = entity.first(2)
            block = blocks.get(name)
            if block:
                base, children = block
                child_transform = transform.combine(insert_transform(entity, base))
                result.extend(expand(children, blocks, child_transform, depth + 1, path + (entity.handle or f"@{index}") + "/", budget))
            # ATTRIB coordinates are in the enclosing coordinate system. Only an
            # explicit INSERT/ATTRIB sequence establishes symbol-label identity.
            attribute_origin = (
                transform.point(entity.number(10), entity.number(20)) if entity.first(66) == "1" else None
            )
            continue
        if entity.kind != "ATTRIB":
            attribute_origin = None
        item = primitive(entity, transform)
        if not item or entity.kind == "ATTDEF":
            continue
        if attribute_origin is not None:
            item["symbolPoint"] = attribute_origin
            item["evidence"] = "INSERT_ATTRIB"
        item["handle"] = path + (entity.handle or f"@{index}")
        result.append(item)
    return result


def point_of(item: dict[str, Any]) -> tuple[float, float]:
    if "point" in item:
        return tuple(item["point"])
    points_value = item.get("points", [])
    if not points_value:
        return 0.0, 0.0
    return sum(point[0] for point in points_value) / len(points_value), sum(point[1] for point in points_value) / len(points_value)


def bbox(item: dict[str, Any]) -> tuple[float, float, float, float]:
    if "points" in item:
        xs = [point[0] for point in item["points"]]
        ys = [point[1] for point in item["points"]]
        return min(xs), min(ys), max(xs), max(ys)
    x, y = point_of(item)
    radius = item.get("radius", 0.0)
    return x - radius, y - radius, x + radius, y + radius


def contains(bounds: tuple[float, float, float, float], point: tuple[float, float], margin: float = 0.0) -> bool:
    return bounds[0] - margin <= point[0] <= bounds[2] + margin and bounds[1] - margin <= point[1] <= bounds[3] + margin


def frame_candidates(items: list[dict[str, Any]]) -> list[tuple[float, float, float, float]]:
    candidates: list[tuple[float, tuple[float, float, float, float]]] = []
    edges: dict[tuple[float, float], set[tuple[float, float]]] = defaultdict(set)
    for item in items:
        if item["kind"] == "line":
            a, b = [tuple(round(n, 4) for n in p) for p in item["points"]]
            if a[0] == b[0] or a[1] == b[1]:
                edges[a].add(b)
                edges[b].add(a)
    for a, neighbors in edges.items():
        for b in neighbors:
            if b[0] <= a[0] or b[1] != a[1]:
                continue
            for d in neighbors:
                if d[0] != a[0] or d[1] <= a[1]:
                    continue
                c = (b[0], d[1])
                if c in edges[b] and c in edges[d]:
                    bounds = (a[0], a[1], c[0], c[1])
                    candidates.append(((c[0] - a[0]) * (c[1] - a[1]), bounds))
    for item in items:
        if item["kind"] != "polyline" or not item.get("closed") or len(item.get("points", [])) not in (4, 5):
            continue
        bounds = bbox(item)
        width, height = bounds[2] - bounds[0], bounds[3] - bounds[1]
        area = width * height
        if width > 0 and height > 0 and area > 1:
            candidates.append((area, bounds))
    if not candidates:
        return []
    candidates.sort(reverse=True, key=lambda value: value[0])
    largest = candidates[0][0]
    selected: list[tuple[float, float, float, float]] = []
    for area, bounds in candidates:
        if area < largest * 0.01:
            break
        if any(sum(abs(a - b) for a, b in zip(bounds, existing)) < 1e-3 for existing in selected):
            continue
        selected.append(bounds)
        if len(selected) >= 80:
            break
    return selected


def chinese_number(value: str) -> int | None:
    value = value.upper()
    value = re.sub(r"(?:层|F)$", "", value)
    value = value.replace("地下", "负")
    if value.startswith("B") and value[1:].isdigit():
        return -int(value[1:])
    negative = value.startswith("负")
    if negative:
        value = value[1:]
    if value.isdigit():
        result = int(value)
        return -result if negative else result
    digits = {"零": 0, "一": 1, "二": 2, "三": 3, "四": 4, "五": 5, "六": 6, "七": 7, "八": 8, "九": 9}
    if value == "十":
        result = 10
    elif "十" in value:
        left, right = value.split("十", 1)
        result = (digits.get(left, 1) * 10) + digits.get(right, 0)
    else:
        result = digits.get(value)
    return -result if negative and result is not None else result


def floor_info(label: str) -> tuple[str, int | None, str, int]:
    number = chinese_number(label)
    if number is None:
        key = re.sub(r"\W+", "-", label).strip("-") or "UNKNOWN"
        return key, None, label, 999
    code = f"B{abs(number)}" if number < 0 else f"F{number}"
    name = f"地下{abs(number)}层" if number < 0 else f"{number}层"
    return code, number, name, number


def profession(title: str) -> str:
    for token, result in PROFESSION_TYPES.items():
        if token in title:
            return result
    return "UNKNOWN"


def choose_frames(
    titles: list[dict[str, Any]], frames: list[tuple[float, float, float, float]],
) -> dict[tuple[float, float], tuple[float, float, float, float] | None]:
    title_points = {point_of(title) for title in titles}
    isolated_frames = set()
    for frame in frames:
        contained = (point for point in title_points if contains(frame, point))
        if next(contained, None) is not None and next(contained, None) is None:
            isolated_frames.add(frame)

    chosen = {}
    for point in title_points:
        containing = [frame for frame in frames if contains(frame, point)]
        if containing:
            # Prefer the outermost frame enclosing a single title position.
            isolated = [frame for frame in containing if frame in isolated_frames]
            chosen[point] = max(isolated or containing, key=lambda value: (value[2] - value[0]) * (value[3] - value[1]))
        else:
            chosen[point] = min(frames, key=lambda value: math.dist(point, ((value[0] + value[2]) / 2, (value[1] + value[3]) / 2)), default=None)
    return chosen


def percent(point: tuple[float, float], bounds: tuple[float, float, float, float]) -> tuple[float, float]:
    width = max(bounds[2] - bounds[0], 1e-9)
    height = max(bounds[3] - bounds[1], 1e-9)
    x = max(0.0, min(100.0, (point[0] - bounds[0]) / width * 100.0))
    y = max(0.0, min(100.0, (bounds[3] - point[1]) / height * 100.0))
    return round(x, 4), round(y, 4)


def compile_recognition_rules(rules: list[dict[str, Any]] | None) -> list[tuple[re.Pattern[str], str, str]]:
    if len(rules or []) > 200:
        raise ValueError("识别规则不能超过 200 条")
    compiled = []
    allowed_types = {"DATA", "VOICE", "ACCESS_CONTROL", "SURVEILLANCE", "AP", "PRINTER", "OTHER"}
    for rule in rules or []:
        source_pattern = str(rule.get("sourcePattern") or "").strip().upper()
        service_type = str(rule.get("serviceType") or "").strip().upper()
        if len(source_pattern) > 128 or source_pattern.count("#") != 1 or service_type not in allowed_types:
            raise ValueError("CAD 识别规则不合法")
        expression = "^" + re.escape(source_pattern).replace(r"\#", r"(?P<number>\d+)") + "$"
        compiled.append((re.compile(expression, re.IGNORECASE), service_type, source_pattern))
    return compiled


def point_candidate(item: dict[str, Any], bounds: tuple[float, float, float, float], rules: list[tuple[re.Pattern[str], str, str]] | None = None) -> dict[str, Any] | None:
    value = item["text"].strip()
    if item.get("symbolPoint"):
        item = item | {"point": item["symbolPoint"]}
    for expression, service_type, source_pattern in rules or []:
        if expression.fullmatch(value):
            x, y = percent(point_of(item), bounds)
            return {
                "handle": item.get("handle"), "localId": value.upper(), "serviceType": service_type,
                "xPercent": x, "yPercent": y, "confidence": 0.9 if item.get("evidence") else 0.55,
                "issueMessage": f"楼栋识别规则 {source_pattern} 命中；须确认实际符号位置和房间",
                "sourceX": point_of(item)[0], "sourceY": point_of(item)[1],
            }
    match = POINT_RE.fullmatch(value)
    if match:
        prefix = match.group("prefix").upper()
        x, y = percent(point_of(item), bounds)
        return {
            "handle": item.get("handle"), "localId": value.upper(), "serviceType": SERVICE_TYPES[prefix],
            "xPercent": x, "yPercent": y, "confidence": 0.9 if item.get("evidence") else 0.55, "issueMessage": "属性块位置" if item.get("evidence") else "编号文字候选，须确认实际符号位置和房间", "sourceX": point_of(item)[0], "sourceY": point_of(item)[1],
        }
    voice = VOICE_RE.fullmatch(value)
    if voice:
        x, y = percent(point_of(item), bounds)
        return {
            "handle": item.get("handle"), "localId": value.upper(), "serviceType": "VOICE",
            "xPercent": x, "yPercent": y, "confidence": 0.55, "issueMessage": "编号文字候选，须确认实际符号位置和房间", "sourceX": point_of(item)[0], "sourceY": point_of(item)[1],
        }
    return None


def is_room_text(value: str) -> bool:
    if not (1 < len(value) <= 24) or TITLE_RE.search(value) or POINT_RE.fullmatch(value) or VOICE_RE.fullmatch(value):
        return False
    if re.fullmatch(r"[0-9.×xX+\-=/]+", value):
        return False
    return any(keyword in value for keyword in ROOM_KEYWORDS) or bool(re.fullmatch(r"\d{2,4}[A-Za-z]?室", value))


def room_candidates(texts: list[dict[str, Any]], bounds: tuple[float, float, float, float]) -> list[dict[str, Any]]:
    candidates: list[dict[str, Any]] = []
    seen: set[tuple[str, int, int]] = set()
    for item in texts:
        value = item["text"].strip()
        if not is_room_text(value):
            continue
        x, y = percent(point_of(item), bounds)
        key = value, round(x), round(y)
        if key in seen:
            continue
        seen.add(key)
        wiring = any(keyword in value for keyword in ("弱电间", "机房", "设备间", "配线间", "监控室"))
        candidates.append({
            "handle": item.get("handle"), "text": value, "name": value,
            "code": f"R{len(candidates) + 1:03d}", "roomType": "WIRING" if wiring else "NORMAL",
            "xPercent": x, "yPercent": y, "confidence": 0.76 if wiring else 0.7,
            "sourceX": point_of(item)[0], "sourceY": point_of(item)[1],
        })
    return candidates


def svg_path(item: dict[str, Any], bounds: tuple[float, float, float, float], scale: float) -> str:
    min_x, min_y, _, max_y = bounds

    def screen(point: tuple[float, float]) -> tuple[float, float]:
        return (point[0] - min_x) * scale, (max_y - point[1]) * scale

    kind = item["kind"]
    if kind == "line":
        first, second = (screen(tuple(point)) for point in item["points"])
        return f'<line x1="{first[0]:.2f}" y1="{first[1]:.2f}" x2="{second[0]:.2f}" y2="{second[1]:.2f}" />'
    if kind == "polyline":
        value = " ".join(f"{x:.2f},{y:.2f}" for x, y in (screen(tuple(point)) for point in item["points"]))
        tag = "polygon" if item.get("closed") else "polyline"
        return f'<{tag} points="{value}" />'
    if kind in ("circle", "arc"):
        x, y = screen(tuple(item["point"]))
        return f'<circle cx="{x:.2f}" cy="{y:.2f}" r="{item["radius"] * scale:.2f}" />'
    if kind == "point":
        x, y = screen(tuple(item["point"]))
        return f'<circle cx="{x:.2f}" cy="{y:.2f}" r="1.5" />'
    if kind == "text":
        x, y = screen(tuple(item["point"]))
        size = max(0.1, item.get("height", 2.5) * scale)
        rotation = -item.get("rotation", 0)
        return f'<text x="{x:.2f}" y="{y:.2f}" transform="rotate({rotation:.2f} {x:.2f} {y:.2f})" font-size="{size:.2f}" fill="#25364d" stroke="none">{html.escape(item["text"])}</text>'
    return ""


def render_svg(items: list[dict[str, Any]], bounds: tuple[float, float, float, float], output: Path) -> None:
    width = max(bounds[2] - bounds[0], 1.0)
    height = max(bounds[3] - bounds[1], 1.0)
    scale = min(1800.0 / width, 1200.0 / height)
    svg_width, svg_height = width * scale, height * scale
    body = "\n".join(svg_path(item, bounds, scale) for item in items)
    document = f'''<svg xmlns="http://www.w3.org/2000/svg" width="{svg_width:.2f}" height="{svg_height:.2f}" viewBox="0 0 {svg_width:.2f} {svg_height:.2f}" role="img">
<rect width="100%" height="100%" fill="#ffffff"/>
<g fill="none" stroke="#25364d" stroke-width="0.7" vector-effect="non-scaling-stroke">{body}</g>
</svg>'''
    output.write_text(document, encoding="utf-8")


def analyze(source: Path, output_dir: Path, regions: list[dict[str, Any]] | None = None, recognition_rules: list[dict[str, Any]] | None = None) -> dict[str, Any]:
    if source.stat().st_size > 256 * 1024 * 1024:
        raise ValueError("DXF 超过 256 MiB")
    LOGGER.info("read_entities")
    sections = split_sections(pairs(decode_dxf(source)))
    if "ENTITIES" not in sections:
        raise ValueError("DXF 缺少 ENTITIES 段")
    header = sections.get("HEADER", [])
    dxf_version = header_value(header, "$ACADVER") or "UNKNOWN"
    units_code = int(header_value(header, "$INSUNITS") or 0)
    model_entities = [entity for entity in entities(sections.pop("ENTITIES")) if entity.first(67, "0") != "1"]
    block_map = parse_blocks(sections.pop("BLOCKS", []))
    LOGGER.info("expand_blocks")
    expanded = expand(model_entities, block_map)
    compiled_rules = compile_recognition_rules(recognition_rules)
    if not expanded:
        raise ValueError("DXF 模型空间没有可解析实体")

    LOGGER.info("match_frames")
    layer_counts: dict[str, Counter[str]] = defaultdict(Counter)
    for item in expanded:
        layer_counts[item["layer"]][item["entityType"]] += 1
    layers = [
        {"name": name, "entityCount": sum(counts.values()), "entityTypes": dict(counts)}
        for name, counts in sorted(layer_counts.items())
    ]

    texts = [item for item in expanded if item["kind"] == "text"]
    titles = [item for item in texts if TITLE_RE.search(item["text"])]
    frames = frame_candidates(expanded)
    warnings = []
    supported = {"LINE", "LWPOLYLINE", "TEXT", "MTEXT", "ATTRIB", "ATTDEF", "POINT", "CIRCLE", "ARC", "INSERT", "SEQEND"}
    unsupported = Counter(entity.kind for entity in model_entities if entity.kind not in supported)
    for _, children in block_map.values():
        unsupported.update(entity.kind for entity in children if entity.kind not in supported)
    if unsupported:
        warnings.append("未支持实体（含块定义）: " + json.dumps(dict(unsupported), ensure_ascii=False))
    if not frames:
        bounds_list = [bbox(item) for item in expanded]
        frames = [(min(b[0] for b in bounds_list), min(b[1] for b in bounds_list), max(b[2] for b in bounds_list), max(b[3] for b in bounds_list))]
        warnings.append("未识别标准图框，使用整图范围；须人工确认楼层及裁剪范围")
    if not titles:
        titles = [{"kind": "text", "text": "待指定", "point": (frames[0][0], frames[0][1])}]
        warnings.append("未识别楼层标题，须人工指定楼层号")
    expanded_titles = []
    for title in titles:
        match = TITLE_RE.search(title["text"])
        label = match.group("floor") if match else "待指定"
        span = re.fullmatch(r"(.+?)[~～至\-](.+?)(?:层|F)", label, re.IGNORECASE)
        if span:
            first, last = chinese_number(span[1]), chinese_number(span[2])
            if first is not None and last is not None and 0 <= last - first <= 99:
                expanded_titles.extend(title | {"floorOverride": f"{number}层"} for number in range(first, last + 1))
                warnings.append(f"{label}按标题范围展开，各楼层点位仍须分别确认")
                continue
        expanded_titles.append(title)
    titles = expanded_titles
    if regions:
        if len(regions) > 80:
            raise ValueError("人工区域超过 80 个")
        titles = []
        for region in regions:
            frame = tuple(float(region[k]) for k in ("minX", "minY", "maxX", "maxY"))
            if not all(math.isfinite(n) for n in frame) or frame[2] <= frame[0] or frame[3] <= frame[1]:
                raise ValueError("人工区域范围不合法")
            floor_no = int(region['floorNo'])
            label = f"B{abs(floor_no)}" if floor_no < 0 else str(floor_no)
            titles.append({"kind": "text", "text": str(region['title']), "floorOverride": label, "frameOverride": frame, "point": (frame[0], frame[1])})
        warnings.append("使用人工图框及楼层配置重新生成候选")

    frames_by_title_point = choose_frames(titles, frames) if not regions else {}
    LOGGER.info("render_sheets")
    item_points = [point_of(item) for item in expanded]
    point_sources = [(item, item.get("symbolPoint", item["point"])) for item in texts]
    sheets: list[dict[str, Any]] = []
    output_dir.mkdir(parents=True, exist_ok=True)
    seen_sheet_keys: set[str] = set()
    seen_frames: set[tuple[str, str, tuple[float, float, float, float]]] = set()
    for title_item in titles:
        match = TITLE_RE.search(title_item["text"])
        floor_label = title_item.get("floorOverride", match.group("floor") if match else "待指定")
        floor_key, floor_no, floor_name, display_order = floor_info(floor_label)
        professional_type = profession(title_item["text"])
        frame = title_item.get("frameOverride") or frames_by_title_point[point_of(title_item)]
        if frame is None:
            continue
        frame_identity = (floor_key, professional_type, frame)
        if frame_identity in seen_frames:
            continue
        seen_frames.add(frame_identity)
        sheet_key = f"{floor_key}-{professional_type}"
        base_key = sheet_key
        suffix = 2
        while sheet_key in seen_sheet_keys:
            sheet_key = f"{base_key}-{suffix}"
            suffix += 1
        seen_sheet_keys.add(sheet_key)
        sheet_items = [item for item, point in zip(expanded, item_points) if contains(frame, point, margin=1e-6)]
        sheet_texts = [item for item in sheet_items if item["kind"] == "text"]
        preview_name = f"{sheet_key.lower()}-{len(sheets) + 1}.svg"
        render_svg(sheet_items, frame, output_dir / preview_name)
        primary = professional_type == "WEAK_CURRENT"
        points_value = [
            candidate for item, position in point_sources
            if contains(frame, position, margin=1e-6) and (candidate := point_candidate(item, frame, compiled_rules))
        ]
        rooms_value = room_candidates(sheet_texts, frame)
        sheets.append({
            "key": sheet_key,
            "title": title_item["text"],
            "floorKey": floor_key,
            "floorCode": floor_key,
            "floorLabel": floor_name,
            "floorName": floor_name,
            "floorNo": floor_no,
            "displayOrder": display_order,
            "professionalType": professional_type,
            "primary": primary,
            "confidence": 0.94 if primary else 0.9,
            "bounds": {"minX": frame[0], "minY": frame[1], "maxX": frame[2], "maxY": frame[3]},
            "entityCount": len(sheet_items),
            "previewFileName": preview_name,
            "rooms": rooms_value,
            "points": points_value,
        })

    if not sheets:
        raise ValueError("识别到了标题，但未能为标题匹配有效图框")
    sheets.sort(key=lambda sheet: (sheet["displayOrder"], 0 if sheet["primary"] else 1, sheet["key"]))
    floor_keys = {sheet["floorKey"] for sheet in sheets}
    return {
        "dxfVersion": dxf_version,
        "units": UNIT_NAMES.get(units_code, f"CODE_{units_code}"),
        "layers": layers,
        "sheets": sheets,
        "symbolMappings": [
            *(recognition_rules or []),
            {"sourcePattern": "D#", "serviceType": "DATA"},
            {"sourcePattern": "AP#", "serviceType": "AP"},
            {"sourcePattern": "JK#", "serviceType": "SURVEILLANCE"},
            {"sourcePattern": "MJ#", "serviceType": "ACCESS_CONTROL"},
            {"sourcePattern": "电话#", "serviceType": "VOICE"},
        ],
        "summary": {
            "warnings": warnings,
            "floorCount": len(floor_keys),
            "sheetCount": len(sheets),
            "expandedEntityCount": len(expanded),
            "modelEntityCount": len(model_entities),
            "blockCount": len(block_map),
        },
    }


CONVERSION_SLOTS = threading.BoundedSemaphore(2)
PARSE_TIMEOUT_SECONDS = 600


class Handler(BaseHTTPRequestHandler):
    server_version = "SmartPatchCadConverter/1.0"

    def do_GET(self) -> None:  # noqa: N802
        if self.path == "/health":
            self.respond(200, {"status": "UP"})
        else:
            self.respond(404, {"message": "Not found"})

    def do_POST(self) -> None:  # noqa: N802
        if self.path != "/convert/building-dxf":
            self.respond(404, {"message": "Not found"})
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if not 0 < length <= 65536:
                raise ValueError("转换请求参数超过限制")
            payload = json.loads(self.rfile.read(length).decode("utf-8"))
            source = Path(payload["sourcePath"]).resolve()
            output = Path(payload["outputDir"]).resolve()
            if not source.is_file() or source.suffix.lower() != ".dxf":
                raise ValueError("sourcePath 必须是存在的 DXF 文件")
            root = os.environ.get("CAD_UPLOAD_ROOT")
            if root and (not source.is_relative_to(Path(root).resolve()) or not output.is_relative_to(Path(root).resolve())):
                raise ValueError("转换路径必须位于上传目录")
            if not CONVERSION_SLOTS.acquire(blocking=False):
                self.respond(503, {"message": "转换器繁忙，请稍后重试"})
                return
            try:
                with tempfile.SpooledTemporaryFile(max_size=1024 * 1024) as stdout, tempfile.SpooledTemporaryFile(max_size=1024 * 1024) as stderr:
                    command = [
                        sys.executable, str(Path(__file__).resolve()),
                        "--parse-file", str(source), "--output-dir", str(output),
                        "--regions-json", json.dumps(payload.get("regions") or []),
                        "--rules-json", json.dumps(payload.get("recognitionRules") or []),
                        "--log-stages",
                    ]
                    try:
                        result = subprocess.run(command, stdout=stdout, stderr=stderr, timeout=PARSE_TIMEOUT_SECONDS)
                    except subprocess.TimeoutExpired:
                        stderr.seek(0)
                        stages = [
                            line for line in stderr.read(2048).decode("utf-8", errors="replace").splitlines()
                            if line.startswith("stage=")
                        ]
                        self.log_message("DXF parse timed out after %ds (%s/%s, %s)",
                                         PARSE_TIMEOUT_SECONDS, source.parent.name, source.name,
                                         stages[-1] if stages else "stage=unknown")
                        self.respond(504, {"message": "CAD 解析超过 10 分钟，任务已终止。请按楼层或专业拆分 DXF 后重试。"})
                        return
                    stdout_size = stdout.tell()
                    stderr.seek(max(0, stderr.tell() - 2000))
                    error_text = stderr.read().decode("utf-8", errors="replace")
                    if result.returncode:
                        raise ValueError(error_text)
                    if stdout_size > 32 * 1024 * 1024:
                        raise ValueError("解析结果超过 32 MiB")
                    stdout.seek(0)
                    response = json.load(stdout)
                self.respond(200, response)
            finally:
                CONVERSION_SLOTS.release()
        except Exception as exception:  # noqa: BLE001
            self.respond(422, {"message": str(exception)})

    def log_message(self, fmt: str, *args: Any) -> None:
        sys.stderr.write("cad-converter: " + fmt % args + "\n")

    def respond(self, status: int, payload: dict[str, Any]) -> None:
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        try:
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError):
            self.log_message("client disconnected while writing HTTP %d response", status)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--parse-file")
    parser.add_argument("--output-dir")
    parser.add_argument("--regions-json", default="[]")
    parser.add_argument("--rules-json", default="[]")
    parser.add_argument("--log-stages", action="store_true")
    parser.add_argument("--host", default="0.0.0.0")
    parser.add_argument("--port", type=int, default=8090)
    args = parser.parse_args()
    if args.parse_file:
        if not args.output_dir:
            parser.error("--output-dir is required with --parse-file")
        if args.log_stages:
            logging.basicConfig(format="stage=%(message)s", level=logging.INFO)
        try:
            result = analyze(Path(args.parse_file).resolve(), Path(args.output_dir).resolve(), json.loads(args.regions_json), json.loads(args.rules_json))
            LOGGER.info("write_result")
            json.dump(result, sys.stdout, ensure_ascii=False)
        except Exception as exception:  # noqa: BLE001
            traceback.print_exc(file=sys.stderr)
            print(str(exception), file=sys.stderr)
            raise SystemExit(1) from exception
        return
    ThreadingHTTPServer((args.host, args.port), Handler).serve_forever()


if __name__ == "__main__":
    main()
