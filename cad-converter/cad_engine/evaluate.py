"""Compare CAD predictions to separately reviewed annotations in original CAD coordinates."""

import argparse
import json
import math
from pathlib import Path

import numpy as np
from scipy.optimize import linear_sum_assignment
from shapely.geometry import shape

FAMILIES = ("rooms", "points", "symbols", "assets", "routes", "connections")


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def number(value):
    return isinstance(value, (float, int)) and not isinstance(value, bool) and math.isfinite(value)


def point(row):
    xy = row.get("position")
    return tuple(xy) if isinstance(xy, (list, tuple)) and len(xy) == 2 and all(map(number, xy)) else None


def geometry(row, kind):
    raw = row.get("geometry")
    if not isinstance(raw, dict) or raw.get("type") != kind:
        return None
    geom = shape(raw)
    return geom if geom.is_valid and not geom.is_empty else None


def v2_predictions(path):
    result = read(path / "result.json")
    sheets = {}
    for sheet in result["sheets"]:
        artifact = sheet["geometryFileName"]
        if Path(artifact).name != artifact:
            raise ValueError("Geometry artifact must be a file in the prediction directory")
        rows = read(path / artifact)
        sheets[sheet["key"]] = {
            family: [{"id": r["key"], "position": (r.get("sourceX"), r.get("sourceY")),
                      "geometry": r.get("sourceGeometry"), "code": r.get("localId"),
                      "category": r.get("category"), "roomId": r.get("roomKey"),
                      "label": r.get("text") or r.get("name") or r.get("label"),
                      "endpoints": [[r.get("sourceDevice"), r.get("sourcePort")],
                                    [r.get("targetDevice"), r.get("targetPort")]]} for r in rows.get(key, ())]
            for family, key in zip(FAMILIES, (*FAMILIES[:-1], "topologyCandidates"))
        }
    return {"sourceSha256": result["summary"]["checksumSha256"], "sheets": sheets,
            "performance": result.get("performance", {})}


def endpoints(row):
    edges = row.get("endpoints")
    if not isinstance(edges, list) or len(edges) != 2:
        return None
    if not all(isinstance(e, list) and len(e) == 2 and isinstance(e[0], str) and e[0].strip() and
               type(e[1]) is int and 0 < e[1] <= 65535 for e in edges):
        return None
    pair = frozenset((device.strip().casefold(), port) for device, port in edges)
    return pair if len(pair) == 2 else None


def paired_quality(family, truth, predicted, profile):
    if family == "rooms" and profile.get("roomMode") == "anchor":
        if not truth.get("label") or truth["label"] != predicted.get("label"):
            return None
        return paired_quality("locations", truth, predicted, profile)
    if family in {"rooms", "routes"}:
        kind = "Polygon" if family == "rooms" else "LineString"
        actual, found = geometry(truth, kind), geometry(predicted, kind)
        if actual is None or found is None:
            return None
        if family == "rooms":
            iou = actual.intersection(found).area / actual.union(found).area
            return iou if iou >= profile["minimumRoomIoU"] else None
        distance = actual.hausdorff_distance(found)
        tolerance = profile["routeToleranceCad"]
        return 1 - distance / tolerance if distance <= tolerance else None
    if family == "connections":
        return 1. if endpoints(truth) is not None and endpoints(truth) == endpoints(predicted) else None
    actual, found = point(truth), point(predicted)
    if actual is None or found is None:
        return None
    if family in {"symbols", "assets"} and truth.get("category") != predicted.get("category"):
        return None
    distance = math.dist(actual, found)
    tolerance = profile["pointToleranceCad"]
    if distance > tolerance:
        return None
    if family == "points" and truth.get("code") != predicted.get("code"):
        return None
    return 1 - distance / tolerance


def partition_errors(truth, detections, minimum_overlap):
    """Count significant one-to-many overlaps in either direction, excluding mere contact."""
    actual = [geometry(row, "Polygon") for row in truth]
    found = [geometry(row, "Polygon") for row in detections]
    fragments = [0] * len(actual)
    merged = [0] * len(found)
    for i, a in enumerate(actual):
        for j, b in enumerate(found):
            if b is None or not a.intersects(b):
                continue
            common = a.intersection(b).area
            if common >= minimum_overlap * b.area:
                fragments[i] += 1
            if common >= minimum_overlap * a.area:
                merged[j] += 1
    return {"splitCandidates": sum(n > 1 for n in fragments), "mergeCandidates": sum(n > 1 for n in merged)}


def match(family, actual, found, profile):
    if not actual or not found:
        return []
    # First maximize the number of matched objects, then use geometry quality to break ties.
    cardinality = min(len(actual), len(found)) + 1
    costs = np.zeros((len(actual), len(found)))
    for i, expected in enumerate(actual):
        for j, observed in enumerate(found):
            quality = paired_quality(family, expected, observed, profile)
            if quality is not None:
                costs[i, j] = cardinality + quality
    i, j = linear_sum_assignment(costs, maximize=True)
    return [(actual[a], found[b]) for a, b in zip(i, j) if costs[a, b] > 0]


def metrics(matches, predicted, actual):
    return {"tp": matches, "fp": predicted - matches, "fn": actual - matches,
            "precision": matches / predicted if predicted else None,
            "recall": matches / actual if actual else None,
            "f1": 2 * matches / (predicted + actual) if predicted + actual else None}


def assignment_metrics(correct, matched, annotated, proposed):
    return {"correct": correct, "eligibleMatchedPoints": matched, "eligibleAnnotatedPoints": annotated,
            "suggestions": proposed, "suggestionCoverage": proposed / annotated if annotated else None,
            "suggestionAccuracy": correct / proposed if proposed else None,
            "accuracyOnMatchedPoints": correct / matched if matched else None,
            "accuracyOnAnnotatedPoints": correct / annotated if annotated else None}


def evaluate(annotations, prediction, profile):
    checksum = annotations.get("sourceSha256")
    if not isinstance(checksum, str) or len(checksum) != 64 or prediction.get("sourceSha256") != checksum:
        raise ValueError("Annotations and predictions must name the same source SHA-256")
    if annotations.get("purpose") not in {"development", "acceptance"}:
        raise ValueError("Declare whether these annotations are development or acceptance data")
    minimum_iou = profile.get("minimumRoomIoU")
    if not number(minimum_iou) or not 0 < minimum_iou <= 1:
        raise ValueError("Specify minimumRoomIoU in (0,1] from the agreed evaluation profile")
    if any(not number(profile.get(key)) or profile[key] <= 0 for key in ("pointToleranceCad", "routeToleranceCad")):
        raise ValueError("Specify positive pointToleranceCad and routeToleranceCad from the agreed evaluation profile")

    sheets = {}
    aggregate = {key: [0, 0, 0] for key in FAMILIES}
    totals = [0, 0, 0]
    suggested = 0
    for key, annotated in annotations["sheets"].items():
        results, pairs = {}, {}
        expected = annotated["objects"]
        observed = prediction["sheets"].get(key, {})
        for family in FAMILIES:
            if family not in expected:
                continue  # An omitted family has not been annotated. An empty list means verified absent.
            truth, detections = expected[family], observed.get(family, [])
            ids = [row.get("id") for row in truth]
            if any(not isinstance(v, str) or not v for v in ids) or len(set(ids)) != len(ids):
                raise ValueError(f"Annotated IDs must be unique in {key}/{family}")
            if any(paired_quality(family, row, row, profile) is None for row in truth):
                raise ValueError(f"Invalid annotation in {key}/{family}")
            pairs[family] = match(family, truth, detections, profile)
            values = [len(pairs[family]), len(detections), len(truth)]
            results[family] = metrics(*values)
            results[family]["matched"] = [{"annotation": a["id"], "prediction": b["id"]} for a, b in pairs[family]]
            if family == "points":
                # Keep the legacy code+location metric. Measure codes independently of identity matching.
                spatial = match("locations", truth, detections, profile)
                numbered = [(a["code"], b.get("code")) for a, b in spatial if a.get("code")]
                correct = sum(a == b for a, b in numbered)
                results[family].update(positionOnly=metrics(len(spatial), len(detections), len(truth)),
                                       matchedCodes=len(numbered), correctCodes=correct,
                                       codeAccuracy=correct / len(numbered) if numbered else None)
            if family == "rooms":
                if profile.get("roomMode") != "anchor":
                    results[family].update(partition_errors(truth, detections, minimum_iou))
                overlaps = [paired_quality(family, a, b, profile) for a, b in pairs[family]]
                named = [(a["label"], b.get("label")) for a, b in pairs[family] if a.get("label")]
                results[family].update(meanMatchedIoU=sum(overlaps) / len(overlaps) if overlaps and profile.get("roomMode") != "anchor" else None,
                                       matchedNames=len(named), correctNames=sum(a == b for a, b in named),
                                       nameAccuracy=sum(a == b for a, b in named) / len(named) if named else None)
            aggregate[family] = [a+b for a, b in zip(aggregate[family], values)]
        if "rooms" in expected and "points" in expected:
            declared_rooms = {room["id"] for room in expected["rooms"]}
            annotated_rooms = [row["roomId"] for row in expected["points"] if row.get("roomId")]
            if not all(room in declared_rooms for room in annotated_rooms):
                raise ValueError(f"Room assignment references an unannotated room on {key}")
            room_ids = {a["id"]: b["id"] for a, b in pairs["rooms"]}
            placement = [(a["roomId"], b.get("roomId")) for a, b in pairs["points"] if a.get("roomId")]
            correct = sum(room_ids.get(room) == found and found is not None for room, found in placement)
            values = [correct, len(placement), len(annotated_rooms)]
            proposed = sum(bool(room) for _, room in placement)
            suggested += proposed
            results["roomAssignment"] = assignment_metrics(*values, proposed)
            totals = [a+b for a, b in zip(totals, values)]
        sheets[key] = {"floor": annotated.get("floor"), "profession": annotated.get("profession"), "metrics": results}
    return {"purpose": annotations["purpose"], "sourceSha256": checksum, "profile": profile, "sheets": sheets,
            "unannotatedPredictionSheets": sorted(set(prediction["sheets"]) - set(sheets)),
            "metrics": {k: metrics(*aggregate[k]) for k in FAMILIES if any(k in s["metrics"] for s in sheets.values())},
            "roomAssignment": assignment_metrics(*totals, suggested),
            "performance": prediction.get("performance", {})}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("annotations", type=Path)
    parser.add_argument("profile", type=Path)
    parser.add_argument("predictions", nargs="+", type=Path, help="V2 run directories or normalized prediction JSON files")
    args = parser.parse_args()
    annotations, profile = read(args.annotations), read(args.profile)
    print(json.dumps([{"prediction": str(p), **evaluate(annotations, v2_predictions(p) if p.is_dir() else read(p), profile)}
                      for p in args.predictions], ensure_ascii=False, indent=2, allow_nan=False))


if __name__ == "__main__":
    main()
