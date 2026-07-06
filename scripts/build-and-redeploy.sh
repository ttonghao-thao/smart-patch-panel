#!/usr/bin/env bash
set -euo pipefail

ENV_FILE="${1:-.env}"

if [[ ! -f "$ENV_FILE" ]]; then
  echo "Missing env file: $ENV_FILE" >&2
  exit 1
fi

set -a
# shellcheck disable=SC1090
. "$ENV_FILE"
set +a

BACKEND_IMAGE="${BACKEND_IMAGE:-smart-patch-panel-backend:latest}"
FRONTEND_IMAGE="${FRONTEND_IMAGE:-smart-patch-panel-frontend:latest}"
NGINX_HTTP_PORT="${NGINX_HTTP_PORT:-8088}"
VITE_GIS_TILE_URL="${VITE_GIS_TILE_URL:-}"

if [[ -z "${APP_BUILD_VERSION:-}" || "${APP_BUILD_VERSION}" == "local" ]]; then
  git_ref="$(git rev-parse --short HEAD 2>/dev/null || echo nogit)"
  APP_BUILD_VERSION="$(date -u +%Y%m%d%H%M%S)-${git_ref}"
fi

echo "Build version: ${APP_BUILD_VERSION}"
echo "Backend image: ${BACKEND_IMAGE}"
echo "Frontend image: ${FRONTEND_IMAGE}"

docker build \
  --build-arg APP_BUILD_VERSION="${APP_BUILD_VERSION}" \
  -t "${BACKEND_IMAGE}" \
  ./backend

docker build \
  --build-arg APP_BUILD_VERSION="${APP_BUILD_VERSION}" \
  --build-arg VITE_GIS_TILE_URL="${VITE_GIS_TILE_URL}" \
  -t "${FRONTEND_IMAGE}" \
  ./frontend

APP_BUILD_VERSION="${APP_BUILD_VERSION}" docker compose --env-file "${ENV_FILE}" up -d --force-recreate backend frontend

echo
docker compose --env-file "${ENV_FILE}" ps backend frontend

echo
echo "Backend health:"
curl -fsS "http://127.0.0.1:${NGINX_HTTP_PORT}/api/health" || true

echo
echo
echo "Frontend build info:"
curl -fsS "http://127.0.0.1:${NGINX_HTTP_PORT}/build-info.json" || true
echo
