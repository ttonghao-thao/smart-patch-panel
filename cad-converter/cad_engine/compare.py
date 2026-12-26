"""Summarize same-source V2 runs without treating detections as ground truth."""
import argparse
import json
from pathlib import Path
from statistics import median

from .evaluate import read


def summarize(directory):
    report = read(directory / "result.json")
    sheets = {}
    for sheet in report["sheets"]:
        name = sheet["geometryFileName"]
        if Path(name).name != name:
            raise ValueError("Invalid geometry file")
        rows = read(directory / name)
        if rows["sheetKey"] != sheet["key"]:
            raise ValueError("Geometry from another sheet")
        rooms, points = rows["rooms"], rows["points"]
        sheets[sheet["key"]] = {
            "rooms": len(rooms),
            "diagnostics": sum(bool(r.get("evidence", {}).get("diagnostic")) for r in rooms),
            "activeUnnamed": sum(not r.get("text") and not r.get("evidence", {}).get("diagnostic") for r in rooms), "unnamed": sum(not r.get("text") for r in rooms),
            "namedPolygons": sum(bool(r.get("text") and r.get("geometry")) for r in rooms),
            "labels": sum(not r.get("geometry") for r in rooms),
            "points": len(points), "symbols": len(rows["symbols"]),
            "linked": sum(bool(p.get("symbolKey")) for p in points),
            "missingCode": sum(not p.get("localId") for p in points),
            "anchorCandidates": sum(r.get("evidence", {}).get("name") == "ROOM_ANCHOR" for r in rooms),
            "anchorSuggestions": sum(p.get("evidence", {}).get("room") in {"ROOM_ANCHOR", "CHECK_ANCHOR"} for p in points),
            "anchorReview": sum(p.get("evidence", {}).get("room") == "REVIEW_ANCHOR" for p in points),
            "roomSuggestions": sum(bool(p.get("roomKey")) for p in points),
        }
    return report["summary"]["checksumSha256"], sheets, report["performance"]


def compare(directories):
    runs = [summarize(path) for path in directories]
    checksum, baseline, _ = runs[0]
    if any(key != checksum or sheets.keys() != baseline.keys() for key, sheets, _ in runs):
        raise ValueError("Source or sheet scope differs")
    return {"source": checksum, "runs": [
        {"sheets": sheets, "total": {k: sum(s[k] for s in sheets.values()) for k in next(iter(sheets.values()), {})},
         "elapsedMs": perf["elapsedMs"], "peakMiB": perf["peakMemoryMb"]}
        for _, sheets, perf in runs],
        "medianMs": median(perf["elapsedMs"] for _, _, perf in runs)}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directories", type=Path, nargs="+")
    print(json.dumps(compare(parser.parse_args().directories), indent=2))
