#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'EOF'
Usage:
  ./scripts/package-deployment.sh [output.zip]

Create a source deployment ZIP from the current committed Git revision.
The working tree must be clean. Ignored files, untracked files, local
dependencies, build outputs, runtime data, and secrets are not included.

Default output:
  ../smart-patch-panel-deploy-<short-commit>.zip
EOF
}

if [[ $# -gt 1 ]]; then
  usage >&2
  exit 2
fi

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then
  usage
  exit 0
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd -P)"

cd "${REPO_ROOT}"

if ! git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "Not a Git working tree: ${REPO_ROOT}" >&2
  exit 1
fi

if [[ -n "$(git status --porcelain=v1 --untracked-files=all)" ]]; then
  echo "Refusing to package a dirty working tree." >&2
  echo "Commit all intended changes, then run this command again:" >&2
  echo "  git status --short" >&2
  exit 1
fi

COMMIT="$(git rev-parse --verify HEAD)"
SHORT_COMMIT="$(git rev-parse --short=12 HEAD)"
ARCHIVE_ROOT="smart-patch-panel"
DEFAULT_OUTPUT="${REPO_ROOT}/../smart-patch-panel-deploy-${SHORT_COMMIT}.zip"
OUTPUT="${1:-${DEFAULT_OUTPUT}}"

OUTPUT_DIR="$(dirname "${OUTPUT}")"
mkdir -p "${OUTPUT_DIR}"
OUTPUT_DIR="$(cd "${OUTPUT_DIR}" && pwd -P)"
OUTPUT="${OUTPUT_DIR}/$(basename "${OUTPUT}")"

if [[ -e "${OUTPUT}" ]]; then
  echo "Refusing to overwrite existing output: ${OUTPUT}" >&2
  exit 1
fi

TRACKED_PATHS="$(git ls-tree -r --name-only "${COMMIT}")"
FORBIDDEN_DIRECTORIES="$(
  printf '%s\n' "${TRACKED_PATHS}" \
    | grep -E '(^|/)(node_modules|\.m2|target|dist|coverage|\.nyc_output|data|logs|uploads)(/|$)' \
    || true
)"
FORBIDDEN_ENV_FILES="$(
  printf '%s\n' "${TRACKED_PATHS}" \
    | awk -F/ '{
        leaf = $NF
        if (leaf ~ /^\.env/ && leaf !~ /\.example$/) {
          print
        }
      }'
)"

if [[ -n "${FORBIDDEN_DIRECTORIES}" || -n "${FORBIDDEN_ENV_FILES}" ]]; then
  echo "Refusing to package forbidden tracked paths:" >&2
  if [[ -n "${FORBIDDEN_DIRECTORIES}" ]]; then
    printf '%s\n' "${FORBIDDEN_DIRECTORIES}" >&2
  fi
  if [[ -n "${FORBIDDEN_ENV_FILES}" ]]; then
    printf '%s\n' "${FORBIDDEN_ENV_FILES}" >&2
  fi
  exit 1
fi

PARTIAL_OUTPUT="${OUTPUT}.partial.$$"
cleanup_partial() {
  rm -f "${PARTIAL_OUTPUT}"
}
trap cleanup_partial EXIT

git archive \
  --format=zip \
  -9 \
  --prefix="${ARCHIVE_ROOT}/" \
  --add-virtual-file="${ARCHIVE_ROOT}/.deployment-commit:${COMMIT}" \
  --output="${PARTIAL_OUTPUT}" \
  "${COMMIT}"

mv "${PARTIAL_OUTPUT}" "${OUTPUT}"
trap - EXIT

ARCHIVE_BYTES="$(stat -f '%z' "${OUTPUT}" 2>/dev/null || stat -c '%s' "${OUTPUT}")"
ARCHIVE_MIB="$(awk -v bytes="${ARCHIVE_BYTES}" 'BEGIN { printf "%.2f", bytes / 1048576 }')"

if command -v sha256sum >/dev/null 2>&1; then
  ARCHIVE_SHA256="$(sha256sum "${OUTPUT}" | awk '{print $1}')"
elif command -v shasum >/dev/null 2>&1; then
  ARCHIVE_SHA256="$(shasum -a 256 "${OUTPUT}" | awk '{print $1}')"
else
  ARCHIVE_SHA256="unavailable"
fi

echo "Deployment ZIP created."
echo "  Commit: ${COMMIT}"
echo "  Output: ${OUTPUT}"
echo "  Size: ${ARCHIVE_MIB} MiB"
echo "  SHA256: ${ARCHIVE_SHA256}"
