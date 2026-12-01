"""Run real HTTP converter checks in an isolated Linux Compose instance."""

import argparse
import json
import os
import shutil
import sys
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen

import ezdxf

URL = "http://127.0.0.1:8090"
TARGET_CPU_LIMIT = 4
TARGET_MEMORY_LIMIT_BYTES = 8 * 1024**3


def send(path, payload=None):
    request = Request(URL + path, data=None if payload is None else json.dumps(payload).encode(),
                      headers={"Content-Type": "application/json"})
    try:
        with urlopen(request, timeout=680) as response:
            return response.status, json.load(response)
    except HTTPError as error:
        with error:
            return error.code, json.load(error)


def resource_state():
    root = Path("/sys/fs/cgroup")
    return {name: (root / name).read_text().strip() for name in
            ("cpu.max", "cpu.stat", "memory.max", "memory.current", "memory.peak", "memory.events", "pids.current")
            if (root / name).is_file()}


def fixture(directory, name, fmt="asc", many_lines=False):
    output = directory / name
    doc = ezdxf.new("R2013")
    doc.units = 4
    model = doc.modelspace()
    model.add_lwpolyline([(0, 0), (1000, 0), (1000, 800), (0, 800)], close=True)
    model.add_text("一层弱电平面图", dxfattribs={"insert": (750, 50), "height": 10})
    model.add_text("D101", dxfattribs={"insert": (400, 200), "height": 10})
    if many_lines:
        for x in range(10, 990, 2):
            for y in range(100, 700, 10):
                model.add_line((x, y), (x+1, y+1))
    doc.saveas(output, fmt=fmt)
    return output


def command(root, source):
    job, token = str(uuid.uuid4().int % 10**18 + 1), str(uuid.uuid4())
    output = root / ".cad-runs" / job / token
    payload = {"schemaVersion": "2.0", "jobId": job, "parseToken": token,
               "sourcePath": str(source), "outputDir": str(output)}
    return payload, output


def convert(payload):
    return send("/convert/building-dxf", payload)


def verify(root, directory, dwgs):
    status, health = send("/health")
    if status != 200 or health.get("schemaVersion") != "2.0" or health.get("maxConcurrentJobs") != 1:
        raise RuntimeError("CAD V2 health contract failed")
    formats = [(fixture(directory, "ascii.dxf"), "ASCII_DXF"), (fixture(directory, "binary.dxf", "bin"), "BINARY_DXF")]
    for index, source in enumerate(dwgs, 1):
        target = directory / f"vendor-{index:02}.dwg"
        shutil.copyfile(source, target)
        formats.append((target, "DWG"))
    lengths = []
    for source, expected in formats:
        payload, run = command(root, source)
        started = time.monotonic()
        status, data = convert(payload)
        if status != 200 or data.get("sourceFormat") != expected or not (run / "outcome.json").exists():
            raise RuntimeError(f"Expected {expected} conversion to pass, received HTTP {status}: {data.get('message')}")
        lengths.append({"format": expected, "bytes": source.stat().st_size,
                        "wallMs": round((time.monotonic()-started)*1000), "run": str(run), **data["performance"]})
    first, run = command(root, fixture(directory, "many-lines.dxf", many_lines=True))
    second, _ = command(root, formats[0][0])
    with ThreadPoolExecutor(max_workers=1) as workers:
        processing = workers.submit(convert, first)
        try:
            deadline = time.monotonic() + 15
            while not (run / "heartbeat.json").exists() and not processing.done() and time.monotonic() < deadline:
                time.sleep(.05)
            busy, _ = convert(second)
            if busy != 503:
                raise RuntimeError(f"Expected global conversion slot to reject a second process, received HTTP {busy}")
        finally:
            if run.is_dir() and not processing.done():
                (run / "cancel").touch()
        cancelled, _ = processing.result(timeout=20)
    following, _ = convert(second)
    if cancelled != 409 or following != 200:
        raise RuntimeError(f"Expected cancellation and slot recovery, received HTTP {cancelled} / {following}")
    return {"health": health, "conversions": lengths,
            "singleSlot": {"duringRun": busy, "cancelled": cancelled, "afterCancellation": following}}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dwg", action="append", type=Path, default=[])
    parser.add_argument("--require-resource-limits", action="store_true",
                        help="Fail unless cgroup v2 reports a four-CPU quota and an 8 GiB memory limit")
    args = parser.parse_args()
    os.umask(0o077)
    root = Path(os.environ["CAD_UPLOAD_ROOT"]).resolve(strict=True)
    directory = root / f"cad-runtime-check-{uuid.uuid4()}"
    directory.mkdir()
    before = resource_state()
    report = verify(root, directory, args.dwg)
    after = resource_state()
    cpu = after.get("cpu.max", "max 100000").split()
    limited = (cpu[0] != "max" and int(cpu[0]) == TARGET_CPU_LIMIT * int(cpu[1])
               and after.get("memory.max") == str(TARGET_MEMORY_LIMIT_BYTES))
    print(json.dumps({**report, "evidenceDirectory": str(directory), "cgroupBefore": before,
                      "cgroupAfter": after,
                      "targetResourceLimits": {"cpus": TARGET_CPU_LIMIT, "memoryBytes": TARGET_MEMORY_LIMIT_BYTES},
                      "targetResourceLimitsObserved": limited}, indent=2, ensure_ascii=False))
    if args.require_resource_limits and not limited:
        sys.exit(2)


if __name__ == "__main__":
    main()
