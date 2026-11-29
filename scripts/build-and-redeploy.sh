#!/usr/bin/env bash
set -euo pipefail

source "$(dirname -- "${BASH_SOURCE[0]}")/compose-env.sh"
init_compose "${1:-}"

version="$(read_compose_json '
import json, sys
print(json.load(sys.stdin)["services"]["backend"]["build"]["args"]["APP_BUILD_VERSION"].replace("$$", "$"))
')"
case "$version" in
  ""|local)
    if [[ -e .git ]]; then
      version="$(git rev-parse --short=12 HEAD)"
      if [[ -n "$(git status --porcelain)" ]]; then
        version="$version-dirty"
      fi
    elif [[ -r .deployment-commit ]]; then
      version="$(cut -c1-12 < .deployment-commit)"
    else
      version="$(date -u +%Y%m%d%H%M%S)-nogit"
    fi
    ;;
esac
export APP_BUILD_VERSION="$version"

printf 'Build version: %s\n' "$APP_BUILD_VERSION"
"${compose[@]}" build backend frontend cad-converter

if ! "${compose[@]}" up --no-build --wait --wait-timeout 300; then
  "${compose[@]}" ps -a || true
  printf 'Compose did not reach the expected startup state. See container logs.\n' >&2
  exit 1
fi
"${compose[@]}" ps

verify_endpoint() {
  local path="$1"
  if ! "${compose[@]}" exec -T frontend wget -T 10 -q -O - "http://127.0.0.1$path" |
    python3 -c '
import json, os, sys
payload = json.load(sys.stdin)
if payload.get("buildVersion") != os.environ["APP_BUILD_VERSION"]:
    sys.exit("Unexpected buildVersion.")
if sys.argv[1] == "/api/health" and payload.get("status") != "UP":
    sys.exit("Backend is not UP.")
' "$path"; then
    printf 'Nginx probe failed: %s\n' "$path" >&2
    return 1
  fi
  printf 'Nginx probe passed: %s (%s)\n' "$path" "$APP_BUILD_VERSION"
}

verify_endpoint /api/health
verify_endpoint /build-info.json
