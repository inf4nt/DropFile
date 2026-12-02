#!/usr/bin/env sh
set -e

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
PROJECT_ROOT=$(CDPATH= cd -- "$SCRIPT_DIR/.." && pwd)
INSTANCE=${DROPFILE_DEV_INSTANCE:-dev2}
PORT=${DROPFILE_DEV_PORT:-18182}

case "$INSTANCE" in
    ""|[!A-Za-z0-9]*|*[!A-Za-z0-9_-]*)
        echo "Invalid DROPFILE_DEV_INSTANCE: use letters, digits, '_' or '-' and start with a letter or digit." >&2
        exit 2
        ;;
esac

case "$PORT" in
    ""|*[!0-9]*)
        echo "Invalid DROPFILE_DEV_PORT: expected a port from 1 to 65535." >&2
        exit 2
        ;;
esac

PORT_NUMBER=$(printf '%s' "$PORT" | sed 's/^0*//')
if [ -z "$PORT_NUMBER" ]; then
    PORT_NUMBER=0
fi
if [ "${#PORT_NUMBER}" -gt 5 ] || [ "$PORT_NUMBER" -lt 1 ] || [ "$PORT_NUMBER" -gt 65535 ]; then
    echo "Invalid DROPFILE_DEV_PORT: expected a port from 1 to 65535." >&2
    exit 2
fi

INSTANCE_HOME="$PROJECT_ROOT/conf/$INSTANCE"
LOG_PATH="$INSTANCE_HOME/logs"
mkdir -p "$INSTANCE_HOME" "$LOG_PATH"

JAR_PATH=
JAR_COUNT=0
for candidate in "$PROJECT_ROOT"/dropfile-daemon/target/dropfile-daemon-*.jar; do
    [ -f "$candidate" ] || continue
    JAR_PATH=$candidate
    JAR_COUNT=$((JAR_COUNT + 1))
done

if [ "$JAR_COUNT" -ne 1 ]; then
    echo "Expected exactly one packaged daemon jar in dropfile-daemon/target; build the project first and remove stale jars." >&2
    exit 1
fi

exec java \
    "-Ddropfile.daemon.application-home.directory=$INSTANCE_HOME" \
    "-Dserver.port=$PORT_NUMBER" \
    "-Dlogging.path=$LOG_PATH" \
    -jar "$JAR_PATH" \
    "$@"
