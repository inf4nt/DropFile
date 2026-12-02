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

INSTANCE_CONF="$PROJECT_ROOT/conf/$INSTANCE"
INSTANCE_SECRETS="$INSTANCE_CONF/conf"
mkdir -p "$INSTANCE_SECRETS"

JAR_PATH=
JAR_COUNT=0
for candidate in "$PROJECT_ROOT"/dropfile-cli/target/dropfile-cli-*.jar; do
    [ -f "$candidate" ] || continue
    JAR_PATH=$candidate
    JAR_COUNT=$((JAR_COUNT + 1))
done

if [ "$JAR_COUNT" -ne 1 ]; then
    echo "Expected exactly one packaged CLI jar in dropfile-cli/target; build the project first and remove stale jars." >&2
    exit 1
fi

exec java \
    "-Ddropfile.daemon.daemon-secrets.directory=$INSTANCE_SECRETS" \
    "-Ddropfile.daemon.installation-seed.directory=$INSTANCE_SECRETS" \
    "-Ddropfile.daemon.host=${DROPFILE_DEV_HOST:-127.0.0.1}" \
    "-Ddropfile.daemon.port=$PORT_NUMBER" \
    -jar "$JAR_PATH" \
    "$@"
