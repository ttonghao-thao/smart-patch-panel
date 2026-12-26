from __future__ import annotations

from itertools import combinations

import numpy as np
from scipy.spatial import cKDTree

from shapely import Point, STRtree
from shapely.geometry import shape

from .sheets import percent, size


def anchors(entities, layer):
    known = set()
    for e in entities:
        if layer(e) not in {"COLUMN", "AXIS", "DOOR", "WINDOW", "WALL"} or not e.bounds:
            continue
        x, y, xx, yy = e.bounds
        if (e.kind == "INSERT" or layer(e) == "COLUMN" or
            (e.paths and len(e.paths[0]) >= 4 and e.paths[0][0] == e.paths[0][-1])):
            known.add(((x + xx) / 2, (y + yy) / 2))
    return sorted(known)[:2500]


def transform(source, target, ref, src):
    if len(source) < 3 or len(target) < 3:
        return None
    a, b = np.asarray(source), np.asarray(target)
    ruler = size(ref)
    target_tree = cKDTree(b)
    centered_a, centered_b = a - np.median(a, axis=0), b - np.median(b, axis=0)
    if min(np.linalg.matrix_rank(centered_a), np.linalg.matrix_rank(centered_b)) < 2:
        return None
    _, sa, va = np.linalg.svd(centered_a, full_matrices=False)
    _, sb, vb = np.linalg.svd(centered_b, full_matrices=False)
    scale = np.median(np.linalg.norm(centered_b, axis=1)) / max(np.median(np.linalg.norm(centered_a, axis=1)), 1e-9)
    options = [(np.eye(2), np.zeros(2)),
               (np.eye(2), np.median(b, axis=0) - np.median(a, axis=0)),
               # Discipline plans of one floor often share a drawing frame, so its offset is a candidate.
               # It has to pass the same anchor agreement below; a shared frame alone never registers.
               (np.eye(2), np.array([ref[0] - src[0], ref[1] - src[1]]))]
    if .1 < scale < 10:
        for flip in (1, -1):
            rotation = flip * va.T @ vb
            if np.linalg.det(rotation) > 0:
                matrix = rotation * scale
                options.append((matrix, np.median(b, axis=0) - np.median(a, axis=0) @ matrix))
    accepted = []
    for matrix, shift in options:
        if not np.isfinite(shift).all():
            continue
        distances, inds = target_tree.query(a @ matrix + shift, distance_upper_bound=ruler*.006)
        inliers = distances < ruler*.006
        ratio = len(set(inds[inliers])) / min(len(a), len(b))
        if inliers.sum() < 3 or ratio < .72 or np.linalg.matrix_rank(a[inliers] - a[inliers].mean(axis=0)) < 2:
            continue
        p = a[inliers]
        q = b[inds[inliers]]
        p0, q0 = p - p.mean(axis=0), q - q.mean(axis=0)
        u, s, v = np.linalg.svd(p0.T @ q0)
        rotation = u @ v
        if np.linalg.det(rotation) < 0:
            continue
        matrix = rotation * s.sum() / (p0*p0).sum()
        shift = q.mean(axis=0) - p.mean(axis=0) @ matrix
        residual = float(np.sqrt(np.mean(np.sum((p @ matrix + shift - q)**2, axis=1))))
        if residual <= ruler*.0025:
            accepted.append((ratio, residual, matrix, shift, len(p)))
    if not accepted:
        return None
    ratio, residual, matrix, shift, count = min(accepted, key=lambda item: (-item[0], item[1]))
    center = np.mean(a, axis=0)
    if any(other[0] > ratio - .04 and np.linalg.norm(center @ matrix + shift - center @ other[2] - other[3]) > ruler*.025
           for other in accepted):
        return None
    basis = [(src[0], src[3]), (src[2], src[3]), (src[0], src[1])]
    anchors_ = []
    for p in basis:
        x, y = percent(p, src)
        target_xy = percent(np.array(p) @ matrix + shift, ref)
        anchors_.append({"sourceX": x, "sourceY": y, "targetX": target_xy[0], "targetY": target_xy[1]})
    return {
        "method": "SIMILARITY_ARCHITECTURAL_ANCHORS", "residual": residual, "matchedAnchorCount": count,
        "anchorCoverage": ratio, "matrix": matrix.tolist(), "translation": shift.tolist(),
        "anchors": anchors_, "transformVersion": 1,
    }


def align(results, refs, issues):
    main = {row["floorKey"]: row for row in results if row["primary"]}
    by_key = {}
    for row in results:
        primary = main.get(row["floorKey"])
        if not primary or primary is row or not row["isPlan"]:
            continue
        source, source_bounds = refs[row["key"]]
        target, target_bounds = refs[primary["key"]]
        alignment = transform(source, target, target_bounds, source_bounds)
        if alignment is None:
            issues.append({"code": "REGISTRATION_UNCERTAIN", "sheetKey": row["key"],
                           "message": "建筑控制点不足、匹配歧义或残差超限，可使用人工三点配准"})
            continue
        row["registration"] = {**alignment, "targetSheetKey": primary["key"]}
        matrix, shift = np.asarray(alignment["matrix"]), np.asarray(alignment["translation"])
        for item in (*row["rooms"], *row["points"], *row["assets"]):
            x, y = np.array([item["sourceX"], item["sourceY"]]) @ matrix + shift
            px, py = percent((x, y), target_bounds)
            if 0 <= px <= 100 and 0 <= py <= 100:
                item.update(floorX=float(x), floorY=float(y), floorXPercent=px, floorYPercent=py,
                            coordinateSheetKey=primary["key"], transformVersion=1)
        by_room = {r["key"]: r for r in row["rooms"]}
        for item in (*row["rooms"], *row["points"]):
            proof = item.get("evidence", {})
            if "anchorPosition" not in proof or "floorXPercent" not in item:
                continue
            if "pointPosition" in proof:
                proof["pointPosition"] = [item["floorXPercent"], item["floorYPercent"]]
                source = by_room.get(item.get("roomKey"))
                if source and "floorXPercent" in source:
                    proof["anchorPosition"] = [source["floorXPercent"], source["floorYPercent"]]
            else:
                proof["anchorPosition"] = [item["floorXPercent"], item["floorYPercent"]]
        for group in (row["points"], row["rooms"]):
            for item in group:
                if item.get("floorX") is None:
                    continue
                if "localId" in item:
                    if item.get("localId"):
                        by_key.setdefault((row["floorKey"], item["localId"], item["serviceType"]), []).append(item)
    for row in main.values():
        for item in row["points"]:
            if item.get("localId"):
                by_key.setdefault((row["floorKey"], item["localId"], item["serviceType"]), []).append(item)
    for items in by_key.values():
        if len(items) < 2 or len(items) > 12:
            continue
        for a, b in combinations(items, 2):
            if a.get("sheetKey") == b.get("sheetKey"):
                continue
            aa = (a.get("floorXPercent", a["xPercent"]), a.get("floorYPercent", a["yPercent"]))
            bb = (b.get("floorXPercent", b["xPercent"]), b.get("floorYPercent", b["yPercent"]))
            if np.linalg.norm(np.array(aa) - np.array(bb)) <= 1.0:
                a.setdefault("mergeSuggestions", []).append({"sheetKey": b.get("sheetKey"), "key": b["key"], "sourceHandles": b["sourceHandles"]})
                b.setdefault("mergeSuggestions", []).append({"sheetKey": a.get("sheetKey"), "key": a["key"], "sourceHandles": a["sourceHandles"]})
            else:
                issues.append({"code": "DUPLICATE_POINT_LOCATION", "sheetKey": a.get("sheetKey"),
                               "message": f"相同编号 {a['localId']} 在已配准图纸的位置不同"})

def review_diagnostics(results):
    """Keep evidence available while avoiding duplicate rooms and empty structural voids in the default draft."""
    projected_items = {}
    for sheet in results:
        for item in (*sheet["points"], *sheet["assets"]):
            if item.get("floorX") is not None:
                projected_items.setdefault(item["coordinateSheetKey"], []).append(Point(item["floorX"], item["floorY"]))
    for sheet in results:
        items = [*sheet["points"], *sheet["assets"]]
        tree = STRtree([Point(p["sourceX"], p["sourceY"]) for p in items] + projected_items.get(sheet["key"], []))
        for room in sheet["rooms"]:
            if not room.get("text") and room.get("sourceGeometry"):
                polygon = shape(room["sourceGeometry"])
                if not len(tree.query(polygon, predicate="intersects")):
                    room["evidence"]["diagnostic"] = "EMPTY_UNNAMED_BOUNDARY"
    primary = {s["key"]: s for s in results if s["primary"]}
    for sheet in results:
        transform = sheet.get("registration")
        if not transform or transform["targetSheetKey"] not in primary:
            continue
        target = primary[transform["targetSheetKey"]]
        candidates = [r for r in target["rooms"] if r.get("text") and r.get("sourceGeometry")]
        shapes = [shape(r["sourceGeometry"]) for r in candidates]
        index = STRtree(shapes)
        for room in sheet["rooms"]:
            if not room.get("text") or not room.get("sourceGeometry") or room.get("coordinateSheetKey") != target["key"]:
                continue
            projected = shape({"type": "Polygon", "coordinates": [
                np.asarray(path) @ transform["matrix"] + transform["translation"]
                for path in room["sourceGeometry"]["coordinates"]]})
            if not projected.is_valid:
                continue
            hits = [i for i in index.query(projected) if candidates[i]["text"] == room["text"] and
                    shapes[i].intersection(projected).area >= .98 * max(shapes[i].area, projected.area)]
            if len(hits) == 1 and not any(p.get("roomKey") == room["key"] for p in (*sheet["points"], *sheet["assets"])):
                room["evidence"].update(diagnostic="DUPLICATE_REGISTERED_ROOM",
                                        primaryRoomKey=candidates[hits[0]]["key"])
