#!/usr/bin/env bash

init_compose() {
  local project_dir env_file
  project_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
  env_file="${1:-${ENV_FILE:-$project_dir/.env}}"
  if [[ "$env_file" != /* ]]; then
    env_file="$PWD/$env_file"
  fi
  if [[ ! -f "$env_file" || ! -r "$env_file" ]]; then
    printf 'Missing or unreadable deployment env file: %s\n' "$env_file" >&2
    return 1
  fi
  if ! command -v python3 >/dev/null; then
    printf 'Python 3 is required to read the resolved Compose configuration.\n' >&2
    return 1
  fi

  cd -- "$project_dir" || return
  compose=(docker compose --env-file "$env_file")
}

read_compose_json() {
  "${compose[@]}" config --format json | python3 -c "$@"
}

service_images() {
  read_compose_json '
import json, sys
services = json.load(sys.stdin)["services"]
for name in sys.argv[1:]:
    print(services[name]["image"])
' "$@"
}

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

start_services() {
  if ! "${compose[@]}" up "$@" --no-build --wait --wait-timeout 300; then
    "${compose[@]}" ps -a || true
    printf 'Compose did not reach the expected startup state. See container logs.\n' >&2
    exit 1
  fi
  "${compose[@]}" ps
}

start_and_verify() {
  start_services "$@"

  verify_endpoint /api/health
  verify_endpoint /build-info.json
}

linux_platform() {
  case "$(docker version --format '{{.Server.Os}}/{{.Server.Arch}}')" in
    linux/amd64) echo linux/amd64 ;;
    linux/arm64) echo linux/arm64 ;;
    *) echo "Expected a Linux amd64 or arm64 Docker server." >&2; return 1 ;;
  esac
}

release_images() {
  if [[ "$3" != cad ]]; then
    export APP_BUILD_VERSION="$1"
    export BACKEND_IMAGE="smart-patch-panel-backend:$1-$2"
    export FRONTEND_IMAGE="smart-patch-panel-frontend:$1-$2"
  fi
  if [[ "$3" != core ]]; then
    export CAD_CONVERTER_IMAGE="smart-patch-panel-cad-converter:$1-$2"
  fi
}
