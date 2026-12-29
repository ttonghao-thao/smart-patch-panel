#!/usr/bin/env bash
# Use only template configuration. Never include a deployment environment file.
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
source scripts/compose-env.sh
case "${1:-}" in
  "") scope=full; services=(backend frontend cad-converter); count=6 ;;
  --core-only) scope=core; services=(backend frontend); count=2 ;;
  --cad-only) scope=cad; services=(cad-converter); count=1 ;;
  --infra-only) scope=infra ;;
  *) scope=invalid ;;
esac
if [[ $# -gt 1 || "$scope" == invalid ]]; then
  echo "Usage: ./scripts/package-offline.sh [--infra-only|--core-only|--cad-only]" >&2
  exit 2
fi
platform="$(linux_platform)"
arch="${platform#linux/}"
export DOCKER_DEFAULT_PLATFORM="$platform"
export POSTGRES_PASSWORD=unused-for-build JWT_SECRET=unused-for-build
compose=(docker compose -f docker-compose.yml --env-file .env.example)
infra=(postgres redis)
broker=(docker compose -f mosquitto/compose.yml --env-file mosquitto/.env.example)
pull_infra() {
  "${compose[@]}" pull "${infra[@]}"
  "${broker[@]}" pull --policy missing
}
temp="$(mktemp -d)"
trap 'rm -rf -- "$temp"' EXIT

if [[ "$scope" == infra ]]; then
  output="$PWD/../smart-patch-panel-infra-linux-$arch.tar"
  [[ ! -e "$output" ]] || { echo "Already exists: $output" >&2; exit 1; }
  pull_infra
  service_images "${infra[@]}" > "$temp/infra.list"
  "${broker[@]}" config --images >> "$temp/infra.list"
  images=()
  while IFS= read -r image; do images+=("$image"); done < "$temp/infra.list"
  for image in "${images[@]}"; do
    if [[ "$(docker image inspect --format '{{.Os}}/{{.Architecture}}' "$image")" != "$platform" ]]; then
      echo "Expected $platform image: $image" >&2
      exit 1
    fi
  done
  docker save -o "$temp/infra.tar" "${images[@]}"
  mv "$temp/infra.tar" "$output"
  sha256sum "$output"
  exit 0
fi

if [[ -n "$(git status --porcelain)" ]]; then
  echo "Commit intended changes before packaging." >&2
  exit 1
fi
revision="$(git rev-parse HEAD)"
version="${revision:0:12}"
suffix=""
if [[ "$scope" != full ]]; then suffix="-$scope"; fi
output="$PWD/../smart-patch-panel$suffix-$version-linux-$arch.tar.gz"
[[ ! -e "$output" ]] || { echo "Already exists: $output" >&2; exit 1; }
mkdir "$temp/smart-patch-panel"
git archive "$revision" "${services[@]}" docker-compose.yml compose.trap.yml \
  redis/redis.conf mosquitto/mosquitto.conf mosquitto/compose.yml mosquitto/.env.example .env.example scripts/compose-env.sh \
  scripts/deploy-offline.sh scripts/prepare-host-volumes.sh | tar -x -C "$temp/smart-patch-panel"
cd "$temp/smart-patch-panel"
release_images "$version" "$arch" "$scope"
"${compose[@]}" build "${services[@]}"
printf '%s\n' "$scope" > .scope
if [[ "$scope" == full ]]; then
  pull_infra
  { "${compose[@]}" config --images && "${broker[@]}" config --images; } | sort -u > images.list
else
  service_images "${services[@]}" > images.list
fi
images=()
while IFS= read -r image; do images+=("$image"); done < images.list
# Manifest IDs differ across Docker image stores. Compare ordered filesystem layer digests.
docker image inspect --format '{{.Os}}/{{.Architecture}} {{json .RootFS.Layers}}' "${images[@]}" > images.layers
awk -v expected="$count" -v target="$platform" '$1 != target {exit 1} END {if (NR != expected) exit 1}' images.layers ||
  { echo "Expected $count images for $platform" >&2; exit 1; }
docker save -o images.tar "${images[@]}"
printf '%s\n' "$revision" > .deployment-commit
printf '%s\n' "$platform" > .platform
sha256sum .scope images.tar images.list images.layers .platform .deployment-commit docker-compose.yml \
  compose.trap.yml redis/redis.conf mosquitto/mosquitto.conf mosquitto/compose.yml mosquitto/.env.example scripts/*.sh .env.example > SHA256SUMS
tar -C "$temp" -czf "$temp/package.tar.gz" --exclude='smart-patch-panel/backend' \
  --exclude='smart-patch-panel/frontend' --exclude='smart-patch-panel/cad-converter' smart-patch-panel
mv "$temp/package.tar.gz" "$output"
sha256sum "$output"
