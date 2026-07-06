#!/bin/sh
set -eu

APP_USER="${APP_USER:-app}"
APP_GROUP="${APP_GROUP:-app}"
UPLOAD_DIR="${APP_UPLOAD_DIR:-/app/uploads}"
LOG_DIR="${LOGGING_FILE_PATH:-/app/logs}"

mkdir -p "$UPLOAD_DIR" "$LOG_DIR"
chown -R "$APP_USER:$APP_GROUP" "$UPLOAD_DIR" "$LOG_DIR" 2>/dev/null || true
chmod -R u+rwX,g+rwX "$UPLOAD_DIR" "$LOG_DIR" 2>/dev/null || true

exec su-exec "$APP_USER:$APP_GROUP" java -jar /app/app.jar
