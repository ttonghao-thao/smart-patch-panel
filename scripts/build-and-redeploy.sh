#!/usr/bin/env bash
set -euo pipefail

source "$(dirname -- "${BASH_SOURCE[0]}")/compose-env.sh"
usage() {
  cat <<'EOF'
Usage: ./scripts/build-and-redeploy.sh [env-file] [options]
  --skip-cad    Build backend and frontend only. Reuse the configured CAD image.
  --no-cache    Disable the Docker build cache for selected services.
  --local       Require local runtime images and never pull during startup.
                Building still requires base images and build dependencies.
  --build-only  Build selected images without starting or stopping containers.
EOF
}

env_path=
skip_cad=false
local_runtime=false
build_only=false
build=(build)
for arg in "$@"; do
  case "$arg" in
    --skip-cad) skip_cad=true ;;
    --no-cache) build+=(--no-cache) ;;
    --local) local_runtime=true ;;
    --build-only) build_only=true ;;
    -h|--help) usage; exit 0 ;;
    -*) usage >&2; exit 2 ;;
    *)
      if [[ -n "$env_path" ]]; then usage >&2; exit 2; fi
      env_path="$arg"
      ;;
  esac
done
init_compose "$env_path"

# Check reused images before replacing any business tags. Compose resolves
# custom image names, overrides and the active Broker profile.
if ! "$build_only" && { "$local_runtime" || "$skip_cad"; }; then
  platform="$(linux_platform)"
  reused="$(read_compose_json '
import json, sys
local_runtime, skip_cad = sys.argv[1:]
for name, service in json.load(sys.stdin)["services"].items():
    if name == "cad-converter":
        required = skip_cad == "true"
    else:
        required = local_runtime == "true" and name not in ("frontend", "backend")
    if required:
        print(name, service["image"])
' "$local_runtime" "$skip_cad")"
  while read -r service image; do
    [[ -n "$service" ]] || continue
    if ! actual="$(docker image inspect --format '{{.Os}}/{{.Architecture}}' "$image" 2>/dev/null)"; then
      printf 'Cannot read local image for %s: %s. Load it first or rebuild it.\n' "$service" "$image" >&2
      exit 1
    fi
    if [[ "$actual" != "$platform" ]]; then
      printf 'Wrong platform for %s (%s): expected %s, got %s.\n' "$service" "$image" "$platform" "$actual" >&2
      exit 1
    fi
    printf 'Reusing %s: %s (%s)\n' "$service" "$image" "$platform"
  done <<< "$reused"
fi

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
build+=(backend frontend)
if ! "$skip_cad"; then build+=(cad-converter); fi
"${compose[@]}" "${build[@]}"

if "$build_only"; then exit 0; fi
if "$local_runtime"; then
  start_and_verify --pull never
else
  start_and_verify
fi
