#!/usr/bin/env bash
set -euo pipefail

source "$(dirname -- "${BASH_SOURCE[0]}")/compose-env.sh"
init_compose "${1:-}"

read_compose_json '
import json, sys
from pathlib import Path

config = json.load(sys.stdin)
directories = {
    volume["source"].replace("$$", "$")
    for service in config["services"].values()
    for volume in service.get("volumes", [])
    if volume["type"] == "bind" and not volume.get("read_only", False)
    and volume.get("bind", {}).get("create_host_path", True)
}
for directory in sorted(directories):
    Path(directory).mkdir(parents=True, exist_ok=True)
    print(directory)
'
