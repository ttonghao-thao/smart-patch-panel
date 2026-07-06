#!/usr/bin/env sh
set -eu

ROOT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
ENV_FILE="${ENV_FILE:-$ROOT_DIR/.env}"

if [ ! -f "$ENV_FILE" ]; then
  ENV_FILE="$ROOT_DIR/.env.example"
fi

env_value() {
  key="$1"
  value="$(printenv "$key" 2>/dev/null || true)"
  if [ -z "$value" ] && [ -f "$ENV_FILE" ]; then
    value="$(awk -F= -v key="$key" '
      $0 !~ /^[[:space:]]*#/ && $1 == key {
        sub(/^[^=]*=/, "")
        gsub(/^[[:space:]]+|[[:space:]]+$/, "")
        gsub(/^"|"$/, "")
        gsub(/^'\''|'\''$/, "")
        print
        exit
      }
    ' "$ENV_FILE")"
  fi
  printf "%s" "$value"
}

resolve_path() {
  path="$1"
  case "$path" in
    /*) printf "%s" "$path" ;;
    *) printf "%s/%s" "$ROOT_DIR" "$path" ;;
  esac
}

prepare_dir() {
  key="$1"
  default_path="$2"
  configured_path="$(env_value "$key")"
  if [ -z "$configured_path" ]; then
    configured_path="$default_path"
  fi
  target_dir="$(resolve_path "$configured_path")"
  mkdir -p "$target_dir"
  chmod -R a+rwX "$target_dir"
  echo "  $key=$target_dir"
}

echo "Preparing host persistence directories from $ENV_FILE"
prepare_dir HOST_POSTGRES_DATA_DIR ./data/postgres
prepare_dir HOST_REDIS_DATA_DIR ./data/redis
prepare_dir HOST_MINIO_DATA_DIR ./data/minio
prepare_dir HOST_MQTT_DATA_DIR ./data/mosquitto
prepare_dir HOST_UPLOAD_DIR ./data/uploads
prepare_dir HOST_BACKEND_LOG_DIR ./logs/backend
prepare_dir HOST_FRONTEND_LOG_DIR ./logs/frontend
prepare_dir HOST_MQTT_LOG_DIR ./logs/mosquitto
