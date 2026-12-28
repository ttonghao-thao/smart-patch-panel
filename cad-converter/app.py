"""HTTP entry point for the standalone CAD recognition process supervisor."""
from __future__ import annotations

import asyncio
import fcntl
import json
import logging
import os
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import time
from pathlib import Path

from fastapi import FastAPI, Request
from fastapi.responses import FileResponse, JSONResponse
from pydantic import ValidationError
from starlette.requests import ClientDisconnect

from cad_engine.contracts import MAX_RESULT_BYTES, ConvertRequest

LOGGER = logging.getLogger("uvicorn.error")
MAX_REQUEST_BYTES = 4 * 1024**2
CGROUP_ROOT = Path("/sys/fs/cgroup")
MAX_PROCESS_ATTEMPTS = 3
MIN_FREE_WORK_BYTES = 256 * 1024**2
TEMPORARY_FILES = re.compile(r"floor-(?:index|S-[a-f0-9]{20})\.(?:cache|pending)|(?:request|attempts|outcome|heartbeat|progress|result)\.tmp|result\.pending(?:\.tmp)?|(?:progress|worker-error|geometry-[0-9]{3})\.json\.tmp")
APP_ROOT = Path(__file__).resolve().parent
app = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)


def setting(key: str, default: int, maximum: int) -> int:
    value = int(os.environ.get(key, default))
    if not 0 < value <= maximum:
        raise ValueError(f"{key} 配置超出允许范围")
    return value


def root_path() -> Path:
    return Path(os.environ["CAD_UPLOAD_ROOT"]).resolve(strict=True)


def checked_paths(payload: ConvertRequest) -> tuple[Path, Path, Path]:
    root = root_path()
    source = Path(payload.sourcePath).resolve(strict=True)
    output = Path(payload.outputDir)
    expected = root / ".cad-runs" / payload.jobId / payload.parseToken
    if not source.is_relative_to(root) or source.is_relative_to(root / ".cad-runs") or not source.is_file():
        raise ValueError("CAD 源文件不在共享上传目录")
    if output != expected or output.resolve() != expected:
        raise ValueError("CAD 输出目录与执行身份不一致")
    return root, source, output


def write_json(path: Path, data: dict):
    temporary = path.with_suffix(".tmp")
    temporary.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
    temporary.replace(path)


def read_json(path: Path) -> dict:
    try:
        with path.open("rb") as stream:
            return json.loads(stream.read(128 * 1024))
    except (FileNotFoundError, OSError, ValueError):
        return {}


def finish(output, status, message=None):
    outcome = {"status": status}
    if message:
        outcome["message"] = message
    write_json(output / "outcome.json", outcome)
    return outcome


def stop_group(process):
    try:
        os.killpg(process.pid, signal.SIGTERM)
    except ProcessLookupError:
        pass
    try:
        process.wait(timeout=3)
    except subprocess.TimeoutExpired:
        pass
    # The group can retain children after its leader exits.
    try:
        os.killpg(process.pid, signal.SIGKILL)
    except ProcessLookupError:
        pass
    process.wait(timeout=3)
    if not Path("/proc/self/stat").is_file():
        return
    deadline = time.monotonic() + 2
    while any(state != "Z" for state, _ in group_processes(process.pid)):
        if time.monotonic() >= deadline:
            raise OSError("CAD 识别进程组尚未确认退出")
        time.sleep(.05)


def group_processes(group):
    proc = Path("/proc")
    if not proc.is_dir():
        return
    for pid in proc.iterdir():
        if not pid.name.isdigit():
            continue
        try:
            tail = (pid / "stat").read_text().rsplit(")", 1)[1].split()
            if int(tail[2]) == group:
                yield tail[0], max(0, int(tail[21]))
        except (OSError, IndexError, ValueError):
            continue


def group_rss(group):
    return sum(pages for _, pages in group_processes(group)) * os.sysconf("SC_PAGE_SIZE")


def memory_budget(configured):
    for path in (CGROUP_ROOT / "memory.max", CGROUP_ROOT / "memory" / "memory.limit_in_bytes"):
        try:
            limit = int(path.read_text())
        except (OSError, ValueError):
            continue
        if 0 < limit < 2**60:
            reserve = max(min(256 * 1024**2, limit // 4), limit // 8)
            return min(configured, limit - reserve)
    return configured


def prune_temporary_artifacts(runs, current, now):
    # Called only under converter.lock. The names below are never valid result or preview references.
    checkpoint = runs / "prune.json"
    if now - read_json(checkpoint).get("epoch", 0) < 3600:
        return
    cutoff = now - 24 * 3600
    for job in runs.iterdir():
        if not re.fullmatch(r"[1-9][0-9]{0,18}", job.name) or job.is_symlink() or not job.is_dir():
            continue
        for run in job.iterdir():
            if run == current or run.is_symlink() or not run.is_dir() or not re.fullmatch(r"[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}", run.name):
                continue
            terminal = run / "outcome.json"
            if not terminal.is_file() or terminal.is_symlink() or terminal.stat().st_mtime >= cutoff:
                continue
            for path in run.iterdir():
                try:
                    if TEMPORARY_FILES.fullmatch(path.name) and not path.is_symlink() and path.is_file() and path.stat().st_mtime < cutoff:
                        path.unlink()
                except FileNotFoundError:
                    continue
    write_json(checkpoint, {"epoch": now})


def working_size(output):
    total = 0
    for directory, _, files in os.walk(output, followlinks=False):
        for name in files:
            try:
                total += (Path(directory) / name).stat(follow_symlinks=False).st_size
            except FileNotFoundError:
                # Progress and result writers use atomic renames.
                continue
    return total


def supervise(payload: ConvertRequest, root: Path, source: Path, output: Path):
    runs = root / ".cad-runs"
    runs.mkdir(mode=0o700, exist_ok=True)
    with (runs / "converter.lock").open("a+b") as lease:
        try:
            fcntl.flock(lease, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            return {"status": 503, "message": "CAD 转换器正在执行任务，请稍后重试"}
        try:
            prune_temporary_artifacts(runs, output, time.time())
        except OSError:
            LOGGER.warning("无法清理 CAD 暂存文件，保留现有识别产物", exc_info=True)
        output.mkdir(parents=True, exist_ok=True, mode=0o700)
        outcome = read_json(output / "outcome.json")
        if outcome:
            return outcome
        if (output / "cancel").exists():
            return finish(output, 409, "识别任务已取消")
        result = output / "result.json"
        if result.is_file() and 0 < result.stat().st_size <= MAX_RESULT_BYTES:
            return finish(output, 200)
        attempts_path = output / "attempts.json"
        attempts = int(read_json(attempts_path).get("started", 0))
        if attempts >= MAX_PROCESS_ATTEMPTS:
            return finish(output, 422, "CAD 识别进程多次中断，已停止自动恢复，请人工重试")
        if shutil.disk_usage(output).free < MIN_FREE_WORK_BYTES:
            return finish(output, 422, "CAD 工作目录剩余空间不足，请释放空间后人工重试")
        timeout = setting("CAD_PARSE_TIMEOUT_SECONDS", 600, 600)
        work_limit = setting("CAD_MAX_WORK_DIR_MB", 2048, 2048) * 1024**2
        memory_limit = memory_budget(setting("CAD_MAX_PROCESS_MEMORY_MB", 3584, 4096) * 1024**2)
        setting("CAD_MAX_CONCURRENT_JOBS", 1, 1)
        request = payload.model_copy(update={"sourcePath": str(source)})
        write_json(output / "request.json", request.model_dump(mode="json"))
        (output / "worker-error.json").unlink(missing_ok=True)
        (output / "progress.json").unlink(missing_ok=True)
        write_json(attempts_path, {"started": attempts + 1})
        start = time.monotonic()
        next_measurement = start
        peak = 0
        with (output / "process.log").open("wb") as log:
            process = subprocess.Popen(
                [sys.executable, "-m", "cad_engine.worker", str(output / "request.json")],
                cwd=APP_ROOT, stdin=subprocess.DEVNULL, stdout=log, stderr=log, start_new_session=True,
                pass_fds=(lease.fileno(),), env={**os.environ, "CAD_RUN_LEASE_FD": str(lease.fileno()),
                                               "CAD_RUN_SUPERVISOR_PID": str(os.getpid())},
            )
            try:
                while process.poll() is None:
                    if (output / "cancel").exists():
                        stop_group(process)
                        return finish(output, 409, "识别任务已取消")
                    now = time.monotonic()
                    if now - start >= timeout:
                        stop_group(process)
                        LOGGER.warning("CAD task timeout job=%s stage=%s", payload.jobId,
                                       read_json(output / "progress.json").get("stage"))
                        return finish(output, 504, f"CAD 识别超过 {timeout} 秒，进程组已终止。请按楼层或专业拆分后重试。")
                    peak = max(peak, group_rss(process.pid))
                    if peak > memory_limit:
                        stop_group(process)
                        LOGGER.warning("CAD task memory budget job=%s stage=%s peakMiB=%.1f budgetMiB=%.1f",
                                       payload.jobId, read_json(output / "progress.json").get("stage"),
                                       peak / 1024**2, memory_limit / 1024**2)
                        return finish(output, 422, "CAD 识别超过内存预算，请按楼层或专业拆分")
                    if now >= next_measurement:
                        work_size = working_size(output)
                        write_json(output / "heartbeat.json", {"epochMs": int(time.time() * 1000),
                                                               "peakMemoryMb": round(peak / 1024**2, 2)})
                        if work_size > work_limit:
                            stop_group(process)
                            return finish(output, 422, "CAD 识别超过工作目录预算，请按楼层或专业拆分")
                        if shutil.disk_usage(output).free < MIN_FREE_WORK_BYTES:
                            stop_group(process)
                            return finish(output, 422, "CAD 工作目录剩余空间不足，进程组已终止")
                        next_measurement = now + 1.
                    time.sleep(.20)
            finally:
                stop_group(process)
        if (output / "cancel").exists():
            return finish(output, 409, "识别任务已取消")
        if process.returncode != 0 or not result.is_file():
            error = read_json(output / "worker-error.json").get("message")
            return finish(output, 422, error or "CAD 识别进程异常退出，可能达到资源限制")
        if working_size(output) > work_limit:
            return finish(output, 422, "CAD 成果超过工作目录预算，请按楼层或专业拆分")
        return finish(output, 200)


@app.get("/health")
def health():
    converter = shutil.which(os.environ.get("CAD_DWG_COMMAND", "dwg2dxf"))
    dwg = converter and os.access(Path(converter).with_name("dwglayers"), os.X_OK)
    return {
        "status": "ok", "schemaVersion": "2.0", "engineVersion": "2.0.0",
        "sourceFormats": ["ASCII_DXF", "BINARY_DXF"] + (["DWG"] if dwg else []),
        "maxConcurrentJobs": 1, "compute": "CPU",
    }


@app.post("/convert/building-dxf")
async def convert(request: Request):
    try:
        if int(request.headers.get("content-length", "0")) > MAX_REQUEST_BYTES:
            return JSONResponse({"message": "转换参数超过 4 MiB"}, 413)
        data = bytearray()
        async for chunk in request.stream():
            data.extend(chunk)
            if len(data) > MAX_REQUEST_BYTES:
                return JSONResponse({"message": "转换参数超过 4 MiB"}, 413)
        payload = ConvertRequest.model_validate_json(bytes(data))
        root, source, output = checked_paths(payload)
    except (ValueError, OSError, ValidationError, KeyError, ClientDisconnect):
        return JSONResponse({"message": "CAD V2 请求、执行身份或共享目录不合法"}, 400)
    try:
        outcome = await asyncio.to_thread(supervise, payload, root, source, output)
    except (OSError, ValueError):
        LOGGER.exception("CAD task supervisor failed job=%s", payload.jobId)
        return JSONResponse({"message": "CAD 无法启动受控转换进程"}, 500)
    if outcome["status"] == 200:
        return FileResponse(output / "result.json", media_type="application/json")
    return JSONResponse({"message": outcome.get("message", "CAD 识别失败")}, outcome["status"])


def campus_job(source: Path):
    runs = root_path() / ".cad-runs"
    runs.mkdir(mode=0o700, exist_ok=True)
    with (runs / "converter.lock").open("a+b") as lease:
        try:
            fcntl.flock(lease, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            return JSONResponse({"message": "转换器忙"}, 503)
        memory_limit = memory_budget(setting("CAD_MAX_PROCESS_MEMORY_MB", 3584, 4096) * 1024**2)
        work_limit = setting("CAD_MAX_WORK_DIR_MB", 2048, 2048) * 1024**2
        deadline = time.monotonic() + min(90, setting("CAD_PARSE_TIMEOUT_SECONDS", 600, 600))
        with tempfile.TemporaryDirectory(dir=runs) as folder:
            proc = subprocess.Popen([sys.executable, "-m", "cad_engine.campus", str(source), folder,
                                     source.with_suffix(".layer").read_text(encoding="utf8")],
                                    cwd=APP_ROOT, start_new_session=True, stdout=subprocess.DEVNULL,
                                    stderr=subprocess.DEVNULL)
            try:
                while proc.poll() is None:
                    if time.monotonic() >= deadline:
                        return JSONResponse({"message": "总图解析超时"}, 504)
                    if (group_rss(proc.pid) > memory_limit or working_size(Path(folder)) > work_limit
                            or shutil.disk_usage(folder).free < MIN_FREE_WORK_BYTES):
                        return JSONResponse({"message": "总图超出转换资源预算"}, 422)
                    time.sleep(.15)
                code = proc.returncode
            finally:
                if proc.poll() is None:
                    stop_group(proc)
            result = Path(folder, "campus.json")
            if code or not result.is_file():
                error = Path(folder, "error.txt")
                return JSONResponse({"message": error.read_text() if error.is_file() else "无法解析总图，请导出标准 DXF"}, 422)
            return JSONResponse(json.loads(result.read_bytes()))


@app.post("/convert/campus/{filename}")
async def convert_campus(filename: str):
    if not re.fullmatch(r"[a-f0-9]{32}\.(dwg|dxf)", filename):
        return JSONResponse({"message": "总图标识错误"}, 400)
    source = root_path() / ".cad-runs" / "campus-sources" / filename
    if source.resolve() != source or not source.is_file() or not source.with_suffix(".layer").is_file():
        return JSONResponse({"message": "总图文件不存在"}, 404)
    return await asyncio.to_thread(campus_job, source)


if __name__ == "__main__":
    import uvicorn

    uvicorn.run(app, host=os.environ.get("CAD_HOST", "0.0.0.0"), port=int(os.environ.get("CAD_PORT", "8090")))
