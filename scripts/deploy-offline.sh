#!/usr/bin/env bash
set -euo pipefail
source "$(dirname -- "${BASH_SOURCE[0]}")/compose-env.sh"
project=
if [[ "${1:-}" == --upgrade ]]; then
  project="$(cd -- "${2:?Expected existing project directory}" && pwd -P)"
  test -f "$project/docker-compose.yml" || { echo "Missing installed Compose project" >&2; exit 1; }
  init_compose "${3:-$project/.env}"
  # Resolve relative mounts, COMPOSE_FILE and the project name from the installation.
  compose+=(--project-directory "$project")
else
  init_compose "${1:-}"
fi
sha256sum -c SHA256SUMS
platform="$(linux_platform)"
if [[ "$platform" != "$(<.platform)" ]]; then
  echo "Package $(<.platform) cannot run on $platform." >&2
  exit 1
fi
export DOCKER_DEFAULT_PLATFORM="$platform"
revision="$(<.deployment-commit)"
scope="$(<.scope)"
release_images "${revision:0:12}" "${platform#linux/}" "$scope"
case "$scope" in
  full)
    [[ -z "$project" ]] || { echo "Full bundle cannot be used for a partial upgrade" >&2; exit 1; }
    resolved="$("${compose[@]}" config --images)"
    while IFS= read -r image; do
      grep -Fxq -- "$image" images.list || { echo "Image outside bundle: $image" >&2; exit 1; }
    done <<< "$resolved" ;;
  core|cad)
    [[ -n "$project" ]] || { echo "Use --upgrade <installed-directory> [env-file]" >&2; exit 1; }
    if [[ "$scope" == core ]]; then services=(backend frontend); else services=(cad-converter); fi
    service_images "${services[@]}" | diff -u images.list -
    for service in "${services[@]}"; do
      if [[ -z "$("${compose[@]}" ps -a -q "$service")" ]]; then
        echo "Missing installed service: $service" >&2
        exit 1
      fi
    done ;;
  *) echo "Unknown bundle scope" >&2; exit 1 ;;
esac
docker load -i images.tar
images=()
while IFS= read -r image; do images+=("$image"); done < images.list
docker image inspect --format '{{.Os}}/{{.Architecture}} {{json .RootFS.Layers}}' "${images[@]}" | diff -u images.layers -
case "$scope" in
  full) start_and_verify --pull never ;;
  core)
    start_and_verify --pull never --no-deps "${services[@]}"
    printf 'APP_BUILD_VERSION=%s\nBACKEND_IMAGE=%s\nFRONTEND_IMAGE=%s\n' "$APP_BUILD_VERSION" "$BACKEND_IMAGE" "$FRONTEND_IMAGE" ;;
  cad)
    start_services --pull never --no-deps "${services[@]}"
    printf 'CAD_CONVERTER_IMAGE=%s\n' "$CAD_CONVERTER_IMAGE" ;;
esac
