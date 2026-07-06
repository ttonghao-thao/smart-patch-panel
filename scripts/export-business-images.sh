#!/usr/bin/env bash
set -euo pipefail

ENV_FILE="${1:-.env}"
OUTPUT="${2:-smart-patch-panel-business-images.tar.gz}"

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

echo "Exporting business images:"
echo "  ${BACKEND_IMAGE}"
echo "  ${FRONTEND_IMAGE}"
echo "Output: ${OUTPUT}"

docker save "${BACKEND_IMAGE}" "${FRONTEND_IMAGE}" | gzip -9 > "${OUTPUT}"

echo
ls -lh "${OUTPUT}"
