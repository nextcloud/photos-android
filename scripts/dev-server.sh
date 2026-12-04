#!/bin/sh
# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later
#
# Starts a Nextcloud for trying the app with a large library (Docker, SQLite, Photos app). Unlike test-server.sh it
# keeps its data in a Docker volume, so photos added with seed-photos.sh survive restarts. Login: admin / admin. Never
# expose this server to a network.
#
#   scripts/dev-server.sh [start|stop|remove|login] [port]
#
# start   starts the server (default port 8090) and waits until it is ready
# stop    stops it, keeping the data
# remove  removes it and its data
# login   prints an nc://login link with a fresh app password for the Android emulator (10.0.2.2); open it with
#         adb shell am start -a android.intent.action.VIEW -d "<link>"
set -eu

ACTION=${1:-start}
PORT=${2:-8090}
IMAGE=${NEXTCLOUD_IMAGE:-nextcloud:33-apache}
NAME=photos-android-dev-server
VOLUME=photos-android-dev-data
URL="http://127.0.0.1:$PORT"

case "$ACTION" in
stop)
    docker stop "$NAME" >/dev/null
    exit 0
    ;;
remove)
    docker rm -f "$NAME" >/dev/null 2>&1 || true
    docker volume rm "$VOLUME" >/dev/null 2>&1 || true
    exit 0
    ;;
login)
    PASSWORD=$(curl -fsS -u admin:admin -H "OCS-APIRequest: true" \
        "$URL/ocs/v2.php/core/getapppassword?format=json" | sed 's/.*"apppassword":"\([^"]*\)".*/\1/')
    echo "nc://login/server:http://10.0.2.2:$PORT&user:admin&password:$PASSWORD"
    exit 0
    ;;
esac

if docker ps -a --format '{{.Names}}' | grep -qx "$NAME"; then
    docker start "$NAME" >/dev/null
else
    docker run -d --name "$NAME" -p "127.0.0.1:$PORT:80" \
        -v "$VOLUME:/var/www/html" \
        -e SQLITE_DATABASE=nextcloud \
        -e NEXTCLOUD_ADMIN_USER=admin \
        -e NEXTCLOUD_ADMIN_PASSWORD=admin \
        -e NEXTCLOUD_TRUSTED_DOMAINS="127.0.0.1 localhost 10.0.2.2" \
        "$IMAGE" >/dev/null
fi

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

docker exec -u www-data "$NAME" php occ app:enable photos >/dev/null
# The first request of a user sets up the account (sample files, folder "Photos").
curl -fsS -o /dev/null -u admin:admin -X PROPFIND -H "Depth: 0" "$URL/remote.php/dav/files/admin/"
echo "$URL (admin / admin)"
