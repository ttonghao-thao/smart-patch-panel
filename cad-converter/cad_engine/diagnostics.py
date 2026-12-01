"""Offline CAD diagnostics. Drawings and all output stay in the operator's local workspace."""

import argparse
import gzip
import json
import os
import uuid
from collections import Counter
from pathlib import Path
from xml.etree import ElementTree as ET

from .contracts import ConvertRequest
from .pipeline import dump, run
from .sheets import percent


def distribution(rows):
    return [{"layer": layer, "kind": kind, "count": count}
            for (layer, kind), count in sorted(Counter((e.layer, e.kind) for e in rows).items())]


class Diagnostics:
    def __init__(self, output):
        self.output = output

    def inventory(self, drawing, layers):
        raw = {}
        for layout in drawing.doc.layouts:
            counts = Counter((e.dxf.get("layer", "0"), e.dxftype()) for e in layout)
            raw[layout.name] = [{"layer": l, "kind": k, "count": n} for (l, k), n in sorted(counts.items())]
        dump(self.output / "inventory.json", {"rawLayouts": raw, "classifications": layers,
             "expandedLayouts": {key: distribution(rows) for key, rows in drawing.layouts.items()},
             "unsupported": dict(drawing.unsupported)})
        with gzip.open(self.output / "entities.ndjson.gz", "wt", encoding="utf-8") as stream:
            for rows in drawing.layouts.values():
                for entity in rows:
                    row = {**entity.reference(), "bounds": entity.bounds, "text": entity.text,
                           "attributeHandles": entity.attribute_handles, "paths": entity.paths}
                    stream.write(json.dumps(row, ensure_ascii=False, allow_nan=False) + "\n")

    def sheet(self, index, sheet, all_rows, selected, analyzed, glyphs, sections, legends, groups, result,
              spaces, identifiers, topology, issues, elapsed):
        points = result["points"]
        stem = f"diagnostics-{index:03}"
        dump(self.output / f"{stem}.json", {
            "sheet": sheet.result(), "found": distribution(all_rows), "selected": distribution(selected),
            "analyzed": distribution(analyzed), "exclusionRegionsCad": sections, "legends": legends,
            "blocks": [e.reference() for e in analyzed if e.block],
            "glyphs": [{"key": g.key, "method": g.method, "source": g.entity.reference(),
                        "templateId": (g.template or {}).get("templateId"), "labelMethod": g.label_method,
                        "label": g.label_entity.reference() if g.label_entity else None,
                        "linkedLabels": g.linked_labels} for g in glyphs],
            "unknownGroups": groups, "spaceAnalysisCad": spaces, "identifierMatching": identifiers,
            "recognized": result, "topologyGraphCad": topology, "issues": issues, "analysisElapsedMs": elapsed,
            "pointEvidenceCounts": {key: dict(Counter(str(p.get("evidence", {}).get(key, "MISSING")) for p in points))
                                    for key in ("symbol", "identifier", "room")},
            "pointConfidenceCounts": dict(Counter(p["confidenceLevel"] for p in points)),
        })
        self.svg(stem, sheet, result, sections, legends, groups, spaces, topology)

    def svg(self, stem, sheet, result, sections, legends, groups, spaces, topology):
        svg = ET.Element("svg", xmlns="http://www.w3.org/2000/svg", viewBox="0 0 100 100",
                         width="1000", height="1000")
        ET.SubElement(svg, "rect", x="0", y="0", width="100", height="100", fill="#fff", stroke="#777")

        def group(name, color):
            return ET.SubElement(svg, "g", id=name, fill="none", stroke=color, **{"stroke-width": ".18"})

        def path(parent, parts, identity="", closed=False):
            commands = ["M " + " L ".join(f"{x},{y}" for x, y in part) + (" Z" if closed else "")
                        for part in parts if part]
            if commands:
                node = ET.SubElement(parent, "path", d=" ".join(commands))
                ET.SubElement(node, "title").text = identity

        for key, color in (("wallSegments", "#87909a"), ("doorBridges", "#e79819")):
            parent = group(key, color)
            for segment in spaces.get(key, ()):
                path(parent, [[percent(p, sheet.bounds) for p in segment]])
        parent = group("exclusion-regions", "#b43bb0")
        for x, y, xx, yy in sections:
            path(parent, [[percent(p, sheet.bounds) for p in ((x, y), (xx, y), (xx, yy), (x, yy))]], closed=True)
        for key, color in (("rooms", "#20865f"), ("routes", "#264dbe")):
            parent = group(key, color)
            for row in result[key]:
                geometry = row.get("geometry")
                if geometry:
                    coords = geometry["coordinates"]
                    path(parent, coords if key == "rooms" else [coords], row["key"], key == "rooms")
        for key, rows, color in (("points", result["points"], "#c13b2a"), ("legends", legends, "#b43bb0"),
                                  ("unknown", (m for g in groups for m in g["members"]), "#83812d")):
            parent = group(key, color)
            for row in rows:
                if "xPercent" in row:
                    node = ET.SubElement(parent, "circle", cx=str(row["xPercent"]), cy=str(row["yPercent"]), r=".35")
                    ET.SubElement(node, "title").text = str(row.get("localId") or row["key"])
        parent = group("topology", "#129c9e")
        for edge in topology.get("edges", ()):
            path(parent, [[percent(edge[p], sheet.bounds) for p in ("from", "to")]], edge["routeKey"])
        ET.ElementTree(svg).write(self.output / f"{stem}.svg", encoding="utf-8", xml_declaration=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path, help="New directory for potentially sensitive recognition artifacts")
    parser.add_argument("--snapshot", type=Path, help="Optional saved recognition configuration JSON")
    args = parser.parse_args()
    source = args.source.resolve(strict=True)
    snapshot = json.loads(args.snapshot.read_text(encoding="utf-8")) if args.snapshot else {}
    output = args.output.resolve()
    os.umask(0o077)
    output.mkdir(mode=0o700)
    request = ConvertRequest(**snapshot, schemaVersion="2.0", jobId="1", parseToken=str(uuid.uuid4()),
                             sourcePath=str(source), outputDir=str(output))
    dump(output / "snapshot.json", request.model_dump(mode="json", exclude={"sourcePath", "outputDir", "parseToken", "jobId", "schemaVersion"}))
    result = run(request, output, diagnostics=Diagnostics(output))
    dump(output / "result.json", result.model_dump(mode="json"))


if __name__ == "__main__":
    main()
