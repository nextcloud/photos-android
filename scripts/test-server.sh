#!/bin/sh
# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later
#
# Starts a throw-away Nextcloud (Docker, SQLite, Photos app included) for the integration tests (SPEC §14) and waits
# until it is ready. Login: admin / admin. Never expose this server to a network.
#
#   scripts/test-server.sh [start|stop] [port]
#
# Environment: NEXTCLOUD_IMAGE (default nextcloud:33-apache).
# Then run: ./gradlew :core:network:testDebugUnitTest -Pphotos.testServer=http://127.0.0.1:<port>
set -eu

ACTION=${1:-start}
PORT=${2:-8089}
IMAGE=${NEXTCLOUD_IMAGE:-nextcloud:33-apache}
NAME=photos-android-test-server

if [ "$ACTION" = "stop" ]; then
    docker rm -f "$NAME" >/dev/null 2>&1 || true
    exit 0
fi

if ! docker ps --format '{{.Names}}' | grep -qx "$NAME"; then
    docker rm -f "$NAME" >/dev/null 2>&1 || true
    docker run -d --name "$NAME" -p "127.0.0.1:$PORT:80" \
        -e SQLITE_DATABASE=nextcloud \
        -e NEXTCLOUD_ADMIN_USER=admin \
        -e NEXTCLOUD_ADMIN_PASSWORD=admin \
        -e NEXTCLOUD_TRUSTED_DOMAINS="127.0.0.1 localhost 10.0.2.2" \
        "$IMAGE" >/dev/null
fi

URL="http://127.0.0.1:$PORT"
TRIES=0
until curl -fs "$URL/status.php" 2>/dev/null | grep -q '"installed":true'; do
    TRIES=$((TRIES + 1))
    if [ "$TRIES" -gt 180 ]; then
        echo "The server did not start." >&2
        docker logs --tail 50 "$NAME" >&2
        exit 1
    fi
    sleep 2
done

occ() { docker exec -u www-data "$NAME" php occ "$@"; }
occ app:enable photos >/dev/null
# The first request of a user copies the sample files (among them the folder "Photos") into the account.
curl -fsS -o /dev/null -u admin:admin -X PROPFIND -H "Depth: 0" "$URL/remote.php/dav/files/admin/"

echo "Ready: $URL (admin / admin). Stop with: scripts/test-server.sh stop"
