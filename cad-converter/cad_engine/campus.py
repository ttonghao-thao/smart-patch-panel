"""Isolated outdoor plan extraction. Geometry is local to this drawing, never geodetic."""
import json
import math
import re
import subprocess
import sys
from collections import Counter
from pathlib import Path

import ezdxf
from shapely import LineString, Point, Polygon, box, union_all

from . import ingestion
from .entities import Drawing

ROOT = Path(__file__).resolve().parents[1]
LIMIT = 256 * 1024**2


def dwg_document(source, work):
    target = work / "ordinary.json"
    subprocess.run(["node", "--max-old-space-size=512", str(ROOT / "dwg/read.mjs"), str(source), str(target)],
                   check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    model, blocks = json.loads(target.read_bytes())
    doc = ezdxf.new()
    names = {name: f"CAD_{i}" for i, (name, _, _) in enumerate(blocks)}
    names_used = set()
    skipped = Counter()

    def xy(p):
        return p["x"], p["y"]

    def populate(space, items):
        for item in items:
            k = item["type"]
            attr = {"layer": item["layer"]}
            try:
                if k == "INSERT" and item["name"] in names:
                    name = item["name"]
                    if name not in names_used:
                        names_used.add(name)
                        origin, children = lookup[name]
                        populate(doc.blocks.new(names[name], base_point=xy(origin)), children)
                    space.add_blockref(names[name], xy(item["insertionPoint"]), dxfattribs=dict(
                        attr, rotation=math.degrees(item["rotation"]), xscale=item["xScale"], yscale=item["yScale"]))
                elif k == "LINE":
                    space.add_line(xy(item["startPoint"]), xy(item["endPoint"]), dxfattribs=attr)
                elif k == "LWPOLYLINE":
                    space.add_lwpolyline([(*xy(v), v.get("bulge", 0)) for v in item["vertices"]],
                                         format="xyb", close=bool(item["flag"] & 512), dxfattribs=attr)
                elif k == "ARC":
                    space.add_arc(xy(item["center"]), item["radius"], math.degrees(item["startAngle"]),
                                  math.degrees(item["endAngle"]), dxfattribs=attr)
                elif k == "CIRCLE":
                    space.add_circle(xy(item["center"]), item["radius"], dxfattribs=attr)
                elif k in ("TEXT", "MTEXT"):
                    space.add_text(item["text"], dxfattribs=attr).set_placement(xy(item.get("startPoint") or item["insertionPoint"]))
                else:
                    skipped[k] += 1
                    continue
                space[-1].set_xdata("SPP", [(1000, item["handle"])])
            except (KeyError, ValueError, TypeError, ezdxf.DXFError):
                skipped[k] += 1

    lookup = {name: (origin, children) for name, origin, children in blocks}
    populate(doc.modelspace(), model)
    return doc, skipped, {alias.lower(): name for name, alias in names.items()}


def extract(source, work, layer=None):
    fmt = ingestion.validate(source, LIMIT)
    if fmt == "DWG":
        doc, skipped, names = dwg_document(source, work)
    else:
        doc, _, _, issues = ingestion.load(source, work, LIMIT, lambda *_: None)
        skipped, names = Counter(i["code"] for i in issues), {}
    drawing = Drawing(doc, 16, 250000)
    drawing.read(doc.modelspace())
    skipped.update(drawing.unsupported)
    items = drawing.layouts["Model"]
    layers = Counter(i.layer for i in items if i.paths)
    candidates = [k for k in layers if re.search(r"光缆|通信|光纤|fiber|comm", k, re.I)]
    layer = layer or (max(candidates, key=layers.get) if candidates else "")
    if layer and layer not in layers:
        raise ValueError("未找到指定管线图层")
    pipes = [(i, p) for i in items if i.layer == layer and i.kind in ("LWPOLYLINE", "POLYLINE", "LINE", "ARC")
             for p in i.paths if len(p) > 1]
    outlines = [Polygon(p) for i in items if re.search("项目边界|用地边界|^SITE$", i.layer, re.I)
                for p in i.paths if len(p) >= 3]
    if outlines:
        region = max(outlines, key=lambda p: p.area).buffer(0)
    else:
        bounds = [i.bounds for i in items if i.paths and i.bounds]
        if not bounds:
            raise ValueError("无可显示的模型空间图元")
        region = box(min(b[0] for b in bounds), min(b[1] for b in bounds),
                     max(b[2] for b in bounds), max(b[3] for b in bounds))
    cx, cy = region.centroid.coords[0]
    span = max(region.bounds[2]-region.bounds[0], region.bounds[3]-region.bounds[1])
    if span <= 0:
        raise ValueError("无有效绘图范围")
    angles = Counter()
    for _, path in pipes:
        for a, b in zip(path, path[1:]):
            angle = math.atan2(b[1]-a[1], b[0]-a[0])
            angles[round(math.degrees(angle)) % 90] += math.dist(a, b)
    angle = math.radians(angles.most_common(1)[0][0] if angles else 0)
    c, s = math.cos(angle)*1000/span, math.sin(angle)*1000/span

    def project(p):
        x, y = p[0]-cx, p[1]-cy
        return round(x*c+y*s, 3), round(x*s-y*c, 3)

    def handle(i):
        return i.raw.get_xdata("SPP")[0].value if i.raw.has_xdata("SPP") else i.handle

    clip = region.buffer(span * .04)
    background, buildings, texts, wells, routes = [], [], [], [], []
    callouts, leaders = [], []
    for i in items:
        if i.point and i.text and len(i.text) <= 40 and re.search("楼|仓储|仓库|门卫|厂房|办公|宿舍|栋|building", i.text, re.I):
            texts.append((i.text, Point(project(i.point))))
        if i.point and clip.covers(Point(i.point)):
            if re.search("井|^SKJ$|^RDKJ$|^WELL$", names.get(i.block.lower(), i.block) or i.layer, re.I):
                wells.append(project(i.point))
        for path in i.paths:
            if i.layer.upper().endswith("TEXT") and len(path) >= 2:
                if len(path) >= 4:
                    callouts.append(Polygon(list(map(project, path))))
                else:
                    leaders.append(list(map(project, path)))
            if len(path) < 2 or not clip.intersects(box(*i.bounds)):
                continue
            line = LineString(list(map(project, path)))
            if line.length < .15:
                continue
            if re.search(r"^建筑$|^建筑轮廓|^building$|^墙体$", i.layer, re.I):
                buildings.append(line)
            if not re.search("DIM|标注|太阳能|AXIS", i.layer, re.I) and i.layer != layer:
                background.append(list(line.simplify(.15).coords))
    for i, p in pipes:
        for a, b in zip(p, p[1:]):
            if not clip.covers(Point(a)) or not clip.covers(Point(b)):
                continue
            if math.dist(project(a), project(b)) > .01:
                routes.append(dict(a=project(a), b=project(b), handle=handle(i)))
    if len(routes) > 2000 or len(buildings) > 12000 or len(background) > 60000:
        raise ValueError("图元过多，请裁切园区或选择独立通信图层")
    if len(callouts) * (len(leaders) + len(texts)) < 200000:
        for callout in callouts:
            labels = [t for t, p in texts if callout.covers(p)]
            if len(labels) == 1:
                for a, b in leaders:
                    for start, end in ((a, b), (b, a)):
                        if callout.distance(Point(start)) < .1:
                            texts.append((labels[0], Point(end)))
    shapes = []
    if buildings:
        merged = union_all([line.buffer(.35, quad_segs=1) for line in buildings])
        for area in getattr(merged, "geoms", [merged]):
            poly = area.convex_hull.simplify(.45)
            if poly.area / poly.length < 1 or poly.area < 16 or poly.area > 800000:
                continue
            dist, text = min(((poly.distance(pos), t) for t, pos in texts), default=(1000, ""))
            if dist > 10 and poly.area < 500:
                continue
            shapes.append(dict(label=text if dist <= 10 else "", points=list(poly.exterior.coords)[:-1]))
    shapes.sort(key=lambda x: (not x["label"], -Polygon(x["points"]).area))
    bounds = Polygon(list(map(project, region.exterior.coords))).bounds if region.geom_type == "Polygon" else (-700, -700, 700, 700)
    return dict(bounds=bounds, background=background, outlines=shapes[:500], wells=wells, segments=routes,
                layer=layer, layers=layers.most_common(500), skipped=sum(skipped.values()), format=fmt)


if __name__ == "__main__":
    src, folder, layer = sys.argv[1:]
    try:
        result = extract(Path(src), Path(folder), layer)
        raw = json.dumps(result, ensure_ascii=False, allow_nan=False, separators=(",", ":")).encode()
        if len(raw) > 16*1024**2:
            raise ValueError()
        Path(folder, "campus.json").write_bytes(raw)
    except ValueError as e:
        if str(e).startswith(("图元过多", "未找到指定", "无可显示", "无有效绘图")):
            Path(folder, "error.txt").write_text(str(e))
        raise
