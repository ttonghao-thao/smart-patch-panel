from __future__ import annotations

import json
import os
import resource
import sys
import traceback
from pathlib import Path

from .contracts import ConvertRequest
from .pipeline import MAX_RESULT, dump, run


def main(path: Path):
    request = ConvertRequest.model_validate_json(path.read_bytes())
    output = Path(request.outputDir)
    limit = int(os.environ.get("CAD_MAX_WORK_DIR_MB", "2048")) * 1024**2
    resource.setrlimit(resource.RLIMIT_FSIZE, (limit, limit))
    try:
        result = run(request, output).model_dump(mode="json")
        encoded = json.dumps(result, ensure_ascii=False, allow_nan=False, separators=(",", ":")).encode()
        if len(encoded) > MAX_RESULT:
            raise ValueError("识别报告超过 32 MiB，请按楼层或专业拆分")
        temporary = output / "result.tmp"
        temporary.write_bytes(encoded)
        temporary.replace(output / "result.json")
    except ValueError as error:
        dump(output / "worker-error.json", {"message": str(error)[:900]})
        return 2
    except Exception:
        traceback.print_exc()
        dump(output / "worker-error.json", {"message": "CAD 引擎处理失败，请使用任务号查询转换日志"})
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(Path(sys.argv[1])))
