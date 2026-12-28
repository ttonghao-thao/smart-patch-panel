from __future__ import annotations

import json
import os
import resource
import sys
import time
from collections import Counter
from pathlib import Path

import cv2
import ezdxf
from shapely import box
from shapely.geometry import shape

from .checkpoints import Checkpoints, select_sheets, write
from .contracts import MAX_RESULT_BYTES, ConvertRequest, Result
from .entities import Drawing
from .ingestion import load
from .registration import align, anchors, review_diagnostics
from .rendering import render
from .sheets import NON_PLANS, Sheet, SpatialSheetIndex, as_sheet, covers, discover, layer_inventory, size
from .spaces import RoomIndex, detect_rooms, partition_clues, suggest_anchors
from .symbols import (
    builtin_templates, capture_selection, exclusions, gather, identifier_rules, match_glyphs, symbol_results,
)
from .topology import topology

UNITS = {0: "UNITLESS", 1: "INCH", 2: "FOOT", 4: "MILLIMETER", 5: "CENTIMETER", 6: "METER"}


def dump(path, value):
    temporary = path.with_name(path.name + ".tmp")
    with temporary.open("w", encoding="utf-8") as stream:
        json.dump(value, stream, ensure_ascii=False, allow_nan=False, separators=(",", ":"))
    temporary.replace(path)


def limits():
    return (
        int(os.environ.get("CAD_MAX_FILE_SIZE_MB", "256")) * 1024**2,
        int(os.environ.get("CAD_MAX_BLOCK_DEPTH", "20")),
        int(os.environ.get("CAD_MAX_EXPANDED_ENTITIES", "2000000")),
    )


def runtime_evidence():
    snapshot = {"configured": {
        "maxConcurrentJobs": int(os.environ.get("CAD_MAX_CONCURRENT_JOBS", "1")),
        "timeoutSeconds": int(os.environ.get("CAD_PARSE_TIMEOUT_SECONDS", "600")),
        "processMemoryMiB": int(os.environ.get("CAD_MAX_PROCESS_MEMORY_MB", "3584")),
        "workDirectoryMiB": int(os.environ.get("CAD_MAX_WORK_DIR_MB", "2048")),
    }}
    paths = {"membership": Path("/proc/self/cgroup"), "cpuMax": Path("/sys/fs/cgroup/cpu.max"),
             "memoryMax": Path("/sys/fs/cgroup/memory.max"), "memoryPeak": Path("/sys/fs/cgroup/memory.peak")}
    for key, path in paths.items():
        try:
            snapshot[key] = path.read_text().strip()
        except OSError:
            continue
    return snapshot


def run(request: ConvertRequest, output: Path, diagnostics=None):
    start = time.monotonic()
    stages = {}
    completed = []
    floor_progress = {}
    current = None
    last = start
    percent_done = 0

    def stage(name, progress, message):
        nonlocal current, last, percent_done
        percent_done = max(percent_done, progress)
        now = time.monotonic()
        if current:
            stages[current] = stages.get(current, 0) + round((now - last) * 1000)
        current, last = name, now
        dump(output / "progress.json", {"stage": name, "progress": percent_done, "message": message, "completed": completed, **floor_progress,
                                        "elapsedMs": round((now - start) * 1000)})

    cv2.setNumThreads(1)
    ezdxf.options.load_proxy_graphics = False
    max_file_size, max_depth, max_entities = limits()
    stage("VALIDATING", 8, "正在检查格式和原始文件")
    doc, source_format, checksum, issues = load(Path(request.sourcePath), output, max_file_size, stage)
    issues = issues[:125]
    drawing = Drawing(doc, max_depth, max_entities)
    cache = Checkpoints(request, output, checksum)
    plan = cache.plan() if diagnostics is None else None
    restored = {}
    if plan:
        sheets = [Sheet(**{**row, "bounds": tuple(row["bounds"])}) for row in plan["sheets"]]
        if request.selection and not any(s.key == request.selection.sheetKey for s in sheets):
            plan = None
    if plan:
        stage("EXPANDING_BLOCKS", 27, "正在按图框索引展开未完成范围")
        layers = plan["layers"]
        sheets = select_sheets(sheets, request)
        roots = {}
        for i, sheet in enumerate(sheets):
            if request.selection and request.selection.sheetKey != sheet.key:
                continue
            saved = None if request.selection else cache.restore(sheet, f"sheet-{i+1:03}.svg")
            if saved:
                restored[sheet.key] = saved
            else:
                roots.setdefault(sheet.layout, set()).update(plan["roots"][sheet.key])
        for layout in doc.layouts:
            if layout.name in roots:
                drawing.read(layout, roots[layout.name])
        drawing.unsupported.update({k: v - drawing.unsupported[k] for k, v in plan["unsupported"].items()})
        drawing.coverage = Counter(plan["coverage"])
        indexes = {key: SpatialSheetIndex(rows) for key, rows in drawing.layouts.items()}
        if not request.selection:
            write(output / "floor-index.cache", plan)
    else:
        stage("EXPANDING_BLOCKS", 27, "正在展开图块并保留属性和来源")
        layouts = {region.layout for region in request.regions}
        for layout in doc.layouts:
            if not layouts or layout.name in layouts:
                drawing.read(layout)
        if not sum(len(items) for items in drawing.layouts.values()):
            raise ValueError("图纸没有可解析实体")
        stage("CLASSIFYING_SHEETS", 35, "正在识别布局、图框、楼层和专业")
        indexes = {key: SpatialSheetIndex(rows) for key, rows in drawing.layouts.items()}
        sheets = discover(drawing, request.regions, indexes)
        layers = layer_inventory(drawing, [profile.model_dump() for profile in request.layerProfiles])
        if not request.selection:
            cache.save_plan(sheets, layers, indexes, drawing)
        sheets = select_sheets(sheets, request)
    if diagnostics is not None:
        diagnostics.inventory(drawing, layers)
    metadata = {r["name"]: r for r in layers}

    def layer(e):
        return metadata[e.layer]["category"]

    if request.selection:
        sheets = [s for s in sheets if s.key == request.selection.sheetKey]
        if not sheets and (region := request.selection.sheetRegion) and region.layout in indexes:
            chosen = as_sheet(region.title, region.layout, (region.minX, region.minY, region.maxX, region.maxY),
                              "REVIEWED_REGION", region.floorNo)
            chosen.key = request.selection.sheetKey
            chosen.primary = request.selection.primary
            sheets = [chosen]
        if not sheets:
            raise ValueError("局部重识别的图纸区域已变化，请刷新后选择")
    if sum(drawing.unsupported.values()):
        issues.append({"code": "ENTITY_COVERAGE", "message": "部分 CAD 图元未参与几何分析，请查看覆盖率",
                       "entityTypes": dict(drawing.unsupported)})

    result, legend_rows, unknowns, geometry_files, reference = [], [], {}, [], {}
    rules = identifier_rules([rule.model_dump() for rule in request.recognitionRules])
    templates = [template.model_dump(exclude_none=True) for template in request.symbolTemplates] + builtin_templates()
    unit_code = int(doc.units or 0)
    option = request.recognitionOptions
    block_cache = {}
    overlay_count = Counter()
    selection_geometry = None
    remaining = Counter(s.floor_key for s in sheets if s.professional not in NON_PLANS)
    floor_progress.update(totalFloors=len(remaining), completedFloors=0)
    pending = {}
    totals = dict.fromkeys(("rooms", "points", "assets", "symbols", "routes", "topologyCandidates"), 0)
    point_methods, point_conflicts = Counter(), 0
    risers = {}

    def flush(indices):
        nonlocal point_conflicts
        batch = [result[index] for index in indices]
        if not request.selection:
            align(batch, reference, issues)
            review_diagnostics(batch)
        for index, item in zip(indices, batch):
            reference.pop(item["key"], None)
            for junction in item["topology"].get("junctions", []):
                if junction["kind"] == "RISER" and junction.get("reference"):
                    risers.setdefault(junction["reference"], []).append({
                        "sheetKey": item["key"], "floorKey": item["floorKey"], **junction})
            point_methods.update(p["evidence"]["identifier"] for p in item["points"])
            point_conflicts += sum(bool(p["evidence"].get("identifierConflict")) for p in item["points"])
            filename = f"geometry-{index+1:03}.json"
            artifact = {"sheetKey": item["key"], "topology": item.pop("topology")}
            for key in totals:
                totals[key] += len(item[key])
                artifact[key] = item.pop(key)
            dump(output / filename, artifact)
            if (output / filename).stat().st_size > MAX_RESULT_BYTES:
                raise ValueError("单图成果超过 32 MiB，请缩小图框或按专业拆分")
            item["geometryFileName"] = filename
        return batch

    for i, sheet in enumerate(sheets):
        floor_progress.update(currentFloor=sheet.floor_label or sheet.title)
        sheet_start = time.monotonic()
        space_trace = {} if diagnostics is not None else None
        identifier_trace = {} if diagnostics is not None else None
        topology_trace = {} if diagnostics is not None else None
        pct = 39 + int(i / len(sheets) * 48)
        stage("ANALYZING_SHEET", pct, f"{sheet.floor_label or sheet.title} · 正在分析 {i+1}/{len(sheets)} 张图纸")
        if sheet.key in restored:
            saved = restored.pop(sheet.key)
            result.append(saved["row"])
            reference[sheet.key] = (saved["anchors"], sheet.bounds)
            groups, legends, sheet_issues = saved["groups"], saved["legends"], saved["issues"]
        else:
            sheet_rows = indexes[sheet.layout].query(sheet.bounds)
            relevant = [e for e in sheet_rows if metadata[e.layer]["selected"]
                        and (not e.point or covers(sheet.bounds, e.owner_point or e.point))]
            # Preserve an attached label outside its visual crop when its physical symbol is inside.
            by_entity = {e.entity_id for e in relevant}
            if relevant:
                for e in drawing.layouts[sheet.layout]:
                    if e.kind == "ATTRIB" and e.parent_id in by_entity and e.entity_id not in by_entity:
                        relevant.append(e)
            glyphs, children = gather(relevant, layer, size(sheet.bounds), block_cache)
            sections, legends = exclusions(relevant, glyphs, sheet.bounds, layer, option.detectLegends)
            recognition_rows = [e for e in relevant if layer(e) != "LEGEND"
                                and (not (e.owner_point or e.point) or not any(covers(b, e.owner_point or e.point)
                                                                             for b in sections))]
            glyphs = [g for g in glyphs if layer(g.entity) != "LEGEND" and not any(covers(b, g.point) for b in sections)]
            sheet_issues = []
            if not sheet.floor_label:
                sheet_issues.append({"code": "FLOOR_UNDETERMINED", "message": "缺少可信楼层标注，请人工指定图框及楼层"})
            if sheet.floor_range:
                sheet_issues.append({"code": "STANDARD_FLOOR_TEMPLATE", "message": "标准层范围作为复核模板，不展开已安装资源"})
            rooms, room_index = detect_rooms(recognition_rows, sheet.bounds, layer, sheet_issues, space_trace, unit_code) if (
                option.detectRooms and sheet.professional not in NON_PLANS
            ) else ([], RoomIndex([], size(sheet.bounds)))
            match_glyphs(glyphs, templates, option.enableImageMatching, sheet_issues)
            symbols, points, assets, groups = symbol_results(glyphs, children, recognition_rows, rules, sheet.bounds,
                                                             room_index, sheet, option, layer, sheet_issues, identifier_trace)
            if rooms:
                supplemental = partition_clues((e for e in sheet_rows if layer(e) == "IGNORE"
                                                and metadata[e.layer]["evidence"] != "PROFILE" and metadata[e.layer]["visible"]), size(sheet.bounds))
                suggest_anchors(rooms, points, room_index.walls + supplemental, size(sheet.bounds), unit_code)
            selection = request.selection
            selection_box = box(*selection.bounds) if selection and selection.bounds else None
            route_bounds = None
            route_rows, route_glyphs = recognition_rows, glyphs
            if selection:
                selected_layers = set(selection.layers)
                if selection_box is not None:
                    left, bottom, right, top = sheet.bounds
                    x0, y0, x1, y1 = selection.bounds
                    route_bounds = (left + (right-left)*x0/100, top - (top-bottom)*y1/100,
                                    left + (right-left)*x1/100, top - (top-bottom)*y0/100)
                    selection_geometry = capture_selection(relevant, route_bounds, selected_layers)
                route_rows = [e for e in recognition_rows if (not selected_layers or e.layer in selected_layers)
                              and (not route_bounds or e.point is None or covers(route_bounds, e.point))]
                route_glyphs = [g for g in glyphs if (not selected_layers or g.entity.layer in selected_layers)
                                and (not route_bounds or covers(route_bounds, g.point))]
            routes, links, topology_report = topology(
                route_rows, route_glyphs, sheet.bounds, layer, "DECLARED_UNIT" if unit_code else "UNCALIBRATED", sheet_issues,
                clip_bounds=route_bounds, trace=topology_trace,
            ) if option.detectRoutes else ([], [], {})
            for items in (rooms, points, assets, routes, links, symbols):
                for item in items:
                    item["sheetKey"] = sheet.key
                    if sheet.primary and "sourceX" in item:
                        item.update(floorX=item["sourceX"], floorY=item["sourceY"], coordinateSheetKey=sheet.key,
                                    transformVersion=1)
            if selection:
                def include(row):
                    if selection.layers and row.get("layer") not in selection.layers and not any(
                        e.get("layer") in selection.layers for e in row.get("sourceEntities", ())
                    ):
                        return False
                    if not selection.bounds:
                        return True
                    geometry = row.get("geometry")
                    if isinstance(geometry, dict) and geometry.get("type") in {"Polygon", "LineString"}:
                        return selection_box.intersects(shape(geometry))
                    if "xPercent" in row:
                        return covers(selection.bounds, (row["xPercent"], row["yPercent"]))
                    if "position" in row:
                        return covers(selection.bounds, row["position"])
                    return False

                rooms, points, symbols, assets = ([row for row in items if include(row)]
                                                  for items in (rooms, points, symbols, assets))
                for group in groups:
                    group["members"] = [member for member in group["members"] if include(member)]
                    group["count"] = len(group["members"])
                legends = [row for row in legends if include(row)]
            result.append({
                **sheet.result(), "entityCount": len(sheet_rows),
                "rooms": rooms, "points": points, "assets": assets,
                "symbols": symbols, "routes": routes, "topologyCandidates": links, "topology": topology_report,
            })
            if diagnostics is not None:
                diagnostics.sheet(i+1, sheet, sheet_rows, relevant, recognition_rows, glyphs, sections, legends, groups,
                                  result[-1], space_trace, identifier_trace, topology_trace, sheet_issues,
                                  round((time.monotonic() - sheet_start)*1000))
            if not request.selection:
                reference[sheet.key] = (anchors(recognition_rows, layer), sheet.bounds)
                stage("RENDERING_SHEET", pct + 2, f"正在渲染 {i+1}/{len(sheets)} 张图纸")
                filename = f"sheet-{i+1:03}.svg"
                paths = render(doc, sheet.layout, sheet_rows, sheet.bounds, output / filename)
                result[-1]["drawingPaths"] = paths
                if not paths:
                    sheet_issues.append({"code": "EMPTY_PREVIEW", "message": "底图无绘图内容，请核对图层开关、图框范围和外部参照"})
                elif not any(metadata[e.layer]["visible"] for e in sheet_rows):
                    sheet_issues.append({"code": "HIDDEN_PREVIEW", "message": "当前图层设置隐藏了全部内容，可在复核中恢复显示"})
                result[-1]["previewFileName"] = filename
        row = result[-1]
        for family in ("rooms", "points", "assets", "routes", "topologyCandidates", "symbols"):
            overlay_count.update(item["confidenceLevel"] for item in row[family])
        if not request.selection:
            cache.save(sheet, row, reference[sheet.key][0], legends, groups, sheet_issues)
            completed.append({"elapsedMs": round((time.monotonic() - sheet_start)*1000),
                              "processPeakMb": round(resource.getrusage(resource.RUSAGE_SELF).ru_maxrss /
                                                     (1024**2 if sys.platform == "darwin" else 1024), 2),
                              "warnings": len(sheet_issues), "title": sheet.title[:128], "floor": sheet.floor_key, "index": i+1,
                              "rooms": len(row["rooms"]), "points": len(row["points"]), "reused": sheet.key in cache.reused})
        for group in groups:
            if not group["count"]:
                continue
            aggregate = unknowns.setdefault(group["key"], {**group, "members": [], "count": 0})
            aggregate["members"].extend({**row, "sheetKey": sheet.key} for row in group["members"])
            aggregate["count"] += group["count"]
        legend_rows.extend({**row, "sheetKey": sheet.key} for row in legends)
        issues.extend({**item, "sheetKey": sheet.key} for item in sheet_issues)
        pending.setdefault(sheet.floor_key, []).append(i)
        if request.selection:
            continue
        if row["isPlan"]:
            remaining[sheet.floor_key] -= 1
            if remaining[sheet.floor_key] == 0:
                batch = flush(pending.pop(sheet.floor_key))
                floor_progress["completedFloors"] += 1
                block_cache.clear()
                if len(remaining) > 1:
                    number = floor_progress["completedFloors"]
                    dump(output / f"ready-{number:03}.json", {
                        "schemaVersion": "2.0", "sheets": batch, "parseToken": request.parseToken,
                        "units": UNITS.get(unit_code, f"DXF_UNIT_{unit_code}"),
                        "summary": {"checksumSha256": checksum}})
                    floor_progress["readyFloors"] = number
        stage("SHEET_READY", min(89, pct+3), f"{sheet.floor_key} · 已暂存 {len(completed)}/{len(sheets)} 张图纸")
    stage("FUSING_RESULTS", 90, "正在汇总跨层规划和识别风险")
    for indices in pending.values():
        flush(indices)
    geometry_files = [{"sheetKey": item["key"], "fileName": item["geometryFileName"]} for item in result]
    stage("WRITING_RESULTS", 97, "正在保存候选、几何和识别证据")
    end = time.monotonic()
    stages[current] = stages.get(current, 0) + round((end - last) * 1000)
    elapsed_ms = round((end - start) * 1000)
    rss = max(resource.getrusage(resource.RUSAGE_SELF).ru_maxrss, resource.getrusage(resource.RUSAGE_CHILDREN).ru_maxrss)
    memory = round(rss / (1024**2 if sys.platform == "darwin" else 1024), 2)
    unit = UNITS.get(unit_code, f"DXF_UNIT_{unit_code}")
    issue_counts = Counter(issue["code"] for issue in issues)
    return Result(
        sourceFormat=source_format, dxfVersion=doc.dxfversion, units=unit, layers=layers, sheets=result,
        symbolMappings=[{"sourcePattern": pattern, "serviceType": kind} for _, kind, pattern in rules],
        geometryFiles=geometry_files, legends=legend_rows, unknownSymbolGroups=list(unknowns.values()), selectionGeometry=selection_geometry,
        issues=issues[:1000], summary={"sheetCount": len(result), "floorNumbers": request.floorNumbers, "units": unit, "checksumSha256": checksum, **totals},
        qualityReport={
            "totals": totals, "confidenceLevels": dict(overlay_count), "issueCounts": dict(issue_counts),
            "pointIdentifierCounts": dict(point_methods), "pointsWithIdentifierConflict": point_conflicts,
            "recognizedEntities": dict(drawing.coverage), "unsupportedEntities": dict(drawing.unsupported),
            "entityCoverage": round(sum(drawing.coverage.values()) /
                                    max(1, sum(drawing.coverage.values()) + sum(drawing.unsupported.values())), 4),
            "crossFloorRisers": {key: rows for key, rows in risers.items() if len({r["floorKey"] for r in rows}) > 1},
            "stageElapsedMs": stages, "rollup": "CANDIDATE_EVIDENCE",
        },
        performance={"elapsedMs": elapsed_ms, "peakMemoryMb": memory, "expandedEntityCount": drawing.expanded,
                     "reusedSheets": len(cache.reused), "indexReused": bool(plan),
                     "sourceEntityCount": plan["expanded"] if plan else drawing.expanded,
                     "runtime": runtime_evidence()},
    )
