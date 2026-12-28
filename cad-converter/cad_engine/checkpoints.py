"""Job-local, short-lived CAD data. Never load executable serialized objects."""
import hashlib
import json
import re
import shutil
from dataclasses import asdict
from pathlib import Path

from .contracts import MAX_RESULT_BYTES


def digest(data):
    return hashlib.sha256(data).hexdigest()


def write(path, value):
    raw = json.dumps(value, ensure_ascii=False, separators=(",", ":"), allow_nan=False).encode()
    if len(raw) > MAX_RESULT_BYTES:
        return
    temp = path.with_suffix(".pending")
    with temp.open("wb") as stream:
        stream.write(digest(raw).encode() + b"\n" + raw)
    temp.replace(path)


def read(path):
    if path.is_symlink() or not path.is_file() or path.stat().st_size > MAX_RESULT_BYTES + 65:
        return {}
    checksum, _, raw = path.read_bytes().partition(b"\n")
    if digest(raw).encode() != checksum:
        return {}
    return json.loads(raw)


class Checkpoints:
    def __init__(self, request, output, checksum):
        self.output = output
        self.locations = [output]
        if request.resumeToken and output.parent.name == request.jobId and output.name == request.parseToken:
            source = output.parent / request.resumeToken
            if source.is_dir() and not source.is_symlink():
                self.locations.append(source)
        # The plan only depends on parsing and classification. Templates can change
        # without losing the expansion index. Rendered results also bind to rules.
        version = digest(b"".join(p.read_bytes() for p in sorted(Path(__file__).parent.glob("*.py"))))
        options = request.model_dump(mode="json", include={"regions", "layerProfiles"})
        self.plan_key = digest(json.dumps([version, request.jobId, checksum, options], sort_keys=True).encode())
        rules = request.model_dump(mode="json", include={"recognitionOptions", "recognitionRules", "symbolTemplates"})
        self.key = digest(json.dumps([self.plan_key, rules], sort_keys=True).encode())
        self.reused = []

    def plan(self):
        for directory in self.locations:
            saved = read(directory / "floor-index.cache")
            if saved.get("key") == self.plan_key:
                return saved
        return None

    def save_plan(self, sheets, layers, indexes, drawing):
        roots = {s.key: sorted({e.entity_id.split("/")[0].split(":")[0]
                                 for e in indexes[s.layout].query(s.bounds)}) for s in sheets}
        write(self.output / "floor-index.cache", {
            "key": self.plan_key, "sheets": [asdict(s) for s in sheets], "layers": layers, "roots": roots,
            "unsupported": drawing.unsupported, "coverage": drawing.coverage, "expanded": drawing.expanded})

    def restore(self, sheet, filename):
        for directory in self.locations:
            saved = read(directory / f"floor-{sheet.key}.cache")
            if saved.get("key") != self.key or saved["row"]["key"] != sheet.key or not saved["row"].get("drawingPaths"):
                continue
            name = saved["row"]["previewFileName"]
            if not re.fullmatch(r"sheet-[0-9]{3}\.svg", name):
                continue
            svg = directory / name
            if svg.is_symlink() or not svg.is_file() or svg.stat().st_size > MAX_RESULT_BYTES:
                continue
            if digest(svg.read_bytes()) != saved["svg"]:
                continue
            if svg != self.output / filename:
                shutil.copyfile(svg, self.output / filename)
            saved["row"]["previewFileName"] = filename
            self.reused.append(sheet.key)
            return saved

    def save(self, sheet, row, anchors, legends, groups, issues):
        if not re.fullmatch("S-[a-f0-9]{20}", sheet.key):
            return
        svg = self.output / row["previewFileName"]
        if svg.stat().st_size > MAX_RESULT_BYTES:
            raise ValueError("图框预览超过 32 MiB，请缩小图框")
        write(self.output / f"floor-{sheet.key}.cache",
              {"key": self.key, "row": row, "anchors": anchors, "legends": legends, "groups": groups,
               "issues": issues, "svg": digest(svg.read_bytes())})


def select_sheets(sheets, request):
    if not request.floorNumbers:
        return sheets
    wanted = request.floorNumbers
    missing = set(wanted) - {s.floor_no for s in sheets if s.primary}
    if missing:
        raise ValueError("未找到指定楼层平面图，请核对图名或选择整图：" + "、".join(map(str, sorted(missing))))
    return sorted((s for s in sheets if s.floor_no in wanted), key=lambda s: wanted.index(s.floor_no))
