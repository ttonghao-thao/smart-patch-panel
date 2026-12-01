"""HTTP entry point for the standalone CAD recognition process supervisor."""
from __future__ import annotations

import asyncio
import fcntl
import json
import logging
import os
import shutil
import signal
import subprocess
import sys
import time
from pathlib import Path

from fastapi import FastAPI, Request
from fastapi.responses import FileResponse, JSONResponse
from pydantic import ValidationError
from starlette.requests import ClientDisconnect

from cad_engine.contracts import MAX_RESULT_BYTES, ConvertRequest

LOGGER = logging.getLogger("uvicorn.error")
MAX_REQUEST_BYTES = 4 * 1024**2
MIB = 1024**2
CGROUP_ROOT = Path("/sys/fs/cgroup")
MAX_LAUNCHES = 2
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


def stop_group(process, force=False):
    try:
        os.killpg(process.pid, signal.SIGKILL if force else signal.SIGTERM)
    except ProcessLookupError:
        pass
    if not force:
        try:
            process.wait(timeout=3)
        except subprocess.TimeoutExpired:
            pass
        # The group can retain children after its leader exits.
        try:
            os.killpg(process.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass
    process.wait()


def group_rss(group):
    proc = Path("/proc")
    if not proc.is_dir():
        return 0
    rss = 0
    for pid in proc.iterdir():
        if not pid.name.isdigit():
            continue
        try:
            tail = (pid / "stat").read_text().rsplit(")", 1)[1].split()
            if int(tail[2]) == group:
                rss += max(0, int(tail[21])) * os.sysconf("SC_PAGE_SIZE")
        except (OSError, IndexError, ValueError):
            continue
    return rss


def memory_budget(configured):
    for path, limit_name, usage_name, cache_name in (
        (CGROUP_ROOT, "memory.max", "memory.current", "inactive_file"),
        (CGROUP_ROOT / "memory", "memory.limit_in_bytes", "memory.usage_in_bytes", "total_inactive_file"),
    ):
        try:
            hard_limit = int((path / limit_name).read_text())
        except (OSError, ValueError):
            continue
        # A near-LONG_MAX v1 value means unlimited. Only measure scoped, limited cgroups.
        if 0 < hard_limit < 2**60:
            reserve = max(min(256 * MIB, hard_limit // 4), hard_limit // 8)
            return min(configured, hard_limit - reserve), (path / usage_name, cache_name)
    return configured, None


def container_working_set(cgroup):
    if cgroup is None:
        return 0
    usage, cache_name = cgroup
    try:
        current = int(usage.read_text())
        stats = dict(line.split() for line in usage.with_name("memory.stat").read_text().splitlines())
        return max(0, current - int(stats.get(cache_name, 0)))
    except (OSError, ValueError):
        return 0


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
        output.mkdir(parents=True, exist_ok=True, mode=0o700)
        outcome = read_json(output / "outcome.json")
        if outcome:
            return outcome
        if (output / "cancel").exists():
            return finish(output, 409, "识别任务已取消")
        result = output / "result.json"
        if result.is_file() and 0 < result.stat().st_size <= MAX_RESULT_BYTES:
            return finish(output, 200)
        attempt = output / "attempt.json"
        launches = read_json(attempt).get("launches", 0)
        if launches >= MAX_LAUNCHES:
            LOGGER.warning("CAD restart limit job=%s token=%s stage=%s", payload.jobId, payload.parseToken,
                           read_json(output / "progress.json").get("stage"))
            return finish(output, 422, "CAD 转换连续中断，已停止重跑。请查看容器资源和日志，拆分图纸后重试。")
        timeout = setting("CAD_PARSE_TIMEOUT_SECONDS", 600, 600)
        work_limit = setting("CAD_MAX_WORK_DIR_MB", 2048, 2048) * MIB
        memory_limit, cgroup = memory_budget(setting("CAD_MAX_PROCESS_MEMORY_MB", 3584, 4096) * MIB)
        setting("CAD_MAX_CONCURRENT_JOBS", 1, 1)
        request = payload.model_copy(update={"sourcePath": str(source)})
        write_json(output / "request.json", request.model_dump(mode="json"))
        if launches:
            LOGGER.warning("CAD restarting interrupted run job=%s token=%s stage=%s", payload.jobId, payload.parseToken,
                           read_json(output / "progress.json").get("stage"))
            previous_log = output / "process.log"
            if previous_log.exists():
                previous_log.replace(output / "process.previous.log")
        (output / "worker-error.json").unlink(missing_ok=True)
        (output / "progress.json").unlink(missing_ok=True)
        (output / "heartbeat.json").unlink(missing_ok=True)
        start = time.monotonic()
        next_heartbeat = start
        peak = 0
        failure = None
        force_stop = False
        with (output / "process.log").open("wb") as log:
            write_json(attempt, {"launches": launches + 1})
            process = subprocess.Popen(
                [sys.executable, "-m", "cad_engine.worker", str(output / "request.json")],
                cwd=APP_ROOT, stdin=subprocess.DEVNULL, stdout=log, stderr=log, start_new_session=True,
                pass_fds=(lease.fileno(),), env={**os.environ, "CAD_RUN_LEASE_FD": str(lease.fileno())},
            )
            try:
                while process.poll() is None:
                    if (output / "cancel").exists():
                        failure = (409, "识别任务已取消")
                        break
                    now = time.monotonic()
                    if now - start >= timeout:
                        failure = (504, f"CAD 识别超过 {timeout} 秒，进程组已终止。请按楼层或专业拆分后重试。")
                        break
                    peak = max(peak, group_rss(process.pid), container_working_set(cgroup))
                    if peak >= memory_limit:
                        failure = (422, "CAD 识别达到内存预算，请按楼层或专业拆分后重试。")
                        force_stop = True
                        break
                    if now >= next_heartbeat:
                        write_json(output / "heartbeat.json", {"epochMs": int(time.time() * 1000),
                                                               "peakMemoryMb": round(peak / MIB, 2)})
                        if working_size(output) > work_limit:
                            failure = (422, "CAD 识别超过工作目录预算，请按楼层或专业拆分后重试。")
                            force_stop = True
                            break
                        next_heartbeat = now + 1.
                    time.sleep(.20)
            finally:
                stop_group(process, force=force_stop)
        if (output / "cancel").exists():
            return finish(output, 409, "识别任务已取消")
        stage = read_json(output / "progress.json").get("stage")
        if failure:
            LOGGER.warning("CAD run stopped job=%s token=%s stage=%s status=%s peakMiB=%.1f budgetMiB=%.1f reason=%s",
                           payload.jobId, payload.parseToken, stage, failure[0], peak / MIB, memory_limit / MIB, failure[1])
            return finish(output, *failure)
        if process.returncode != 0 or not result.is_file():
            error = read_json(output / "worker-error.json").get("message")
            LOGGER.warning("CAD worker exited job=%s token=%s stage=%s exit=%s peakMiB=%.1f budgetMiB=%.1f%s",
                           payload.jobId, payload.parseToken, stage, process.returncode, peak / MIB, memory_limit / MIB,
                           " (see process.log)" if not error else "")
            return finish(output, 422, error or "CAD 识别进程异常退出，可能达到资源限制")
        if working_size(output) > work_limit:
            return finish(output, 422, "CAD 成果超过工作目录预算，请按楼层或专业拆分")
        return finish(output, 200)


@app.get("/health")
def health():
    return {
        "status": "ok", "schemaVersion": "2.0", "engineVersion": "2.0.0",
        "sourceFormats": ["ASCII_DXF", "BINARY_DXF"] + (["DWG"] if shutil.which(os.environ.get("CAD_DWG_COMMAND", "dwg2dxf")) else []),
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


if __name__ == "__main__":
    import uvicorn

    uvicorn.run(app, host=os.environ.get("CAD_HOST", "0.0.0.0"), port=int(os.environ.get("CAD_PORT", "8090")))
