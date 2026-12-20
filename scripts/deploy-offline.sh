#!/usr/bin/env bash
set -euo pipefail
source "$(dirname -- "${BASH_SOURCE[0]}")/compose-env.sh"
init_compose "${1:-}"
sha256sum -c SHA256SUMS
platform="$(linux_platform)"
if [[ "$platform" != "$(<.platform)" ]]; then
  echo "Package $(<.platform) cannot run on $platform." >&2
  exit 1
fi
export DOCKER_DEFAULT_PLATFORM="$platform"
revision="$(<.deployment-commit)"
release_images "${revision:0:12}" "${platform#linux/}"
resolved="$("${compose[@]}" config --images)"
while IFS= read -r image; do
  grep -Fxq -- "$image" images.list || { echo "Image outside bundle: $image" >&2; exit 1; }
done <<< "$resolved"
docker load -i images.tar
mapfile -t images < images.list
docker image inspect --format '{{.Os}}/{{.Architecture}} {{json .RootFS.Layers}}' "${images[@]}" | diff -u images.layers -
start_and_verify --pull never
