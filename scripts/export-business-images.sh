#!/usr/bin/env bash
set -euo pipefail

output="${2:-smart-patch-panel-business-images.tar.gz}"
if [[ "$output" != /* ]]; then
  output="$PWD/$output"
fi
if [[ -d "$output" ]]; then
  printf 'Image archive output is a directory: %s\n' "$output" >&2
  exit 1
fi

source "$(dirname -- "${BASH_SOURCE[0]}")/compose-env.sh"
init_compose "${1:-}"
image_list="$(read_compose_json '
import json, sys

services = json.load(sys.stdin)["services"]
for name in ("backend", "frontend", "cad-converter"):
    print(services[name]["image"])
')"
images=()
while IFS= read -r image; do
  images+=("$image")
done <<< "$image_list"

temporary="$(mktemp "${output}.tmp.XXXXXX")"
trap 'rm -f -- "$temporary"' EXIT
docker save "${images[@]}" | gzip -9 > "$temporary"
mv -f -- "$temporary" "$output"
ls -lh "$output"
