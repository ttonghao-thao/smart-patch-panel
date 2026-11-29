#!/bin/sh
set -eu

APP_USER="${APP_USER:-app}"
APP_GROUP="${APP_GROUP:-app}"
UPLOAD_DIR="${APP_UPLOAD_DIR:-/app/uploads}"
LOG_DIR="${LOGGING_FILE_PATH:-/app/logs}"

has_access() {
    su-exec "$APP_USER:$APP_GROUP" sh -c 'test -r "$1" && test -w "$1" && test -x "$1"' sh "$1"
}

for directory in "$UPLOAD_DIR" "$LOG_DIR"; do
    mkdir -p "$directory"
    if ! has_access "$directory"; then
        chown "$APP_USER:$APP_GROUP" "$directory"
        chmod u+rwx "$directory"
    fi
    if ! has_access "$directory"; then
        printf 'Runtime user cannot access %s\n' "$directory" >&2
        exit 1
    fi
done

exec su-exec "$APP_USER:$APP_GROUP" java -jar /app/app.jar
