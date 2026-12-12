#!/bin/sh
# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later
#
# Starts a throw-away Nextcloud (Docker, SQLite, Photos app included) for the integration tests (SPEC §14) and waits
# until it is ready. Login: admin / admin. Never expose this server to a network.
#
#   scripts/test-server.sh [start|stop|reset] [port]
#
# reset: throws the server away and starts a clean one. Do this when the integration tests fail on a server that has
# run for a while: tests and manual checks change its state (for example a rewritten /Photos/Frog.jpg loses its EXIF
# metadata, or a geotagged photo's place is not named), and ServerIntegrationTest (EXIF, capture offsets),
# AlbumServerIntegrationTest and PlaceServerIntegrationTest then fail although the app is fine.
#
# Also starts an HTTPS proxy with a self-signed certificate (Caddy) on port 8443, for the certificate trust tests.
#
# Environment: NEXTCLOUD_IMAGE (default nextcloud:33-apache; a Nextcloud 36 image runs the pending Sharing API tests of
# SH-7), RECOGNIZE=1 (installs Recognize and gives admin's sample photos faces, scripts/recognize-faces.sh, for the
# people tests; needs the app store), TLS_HOST (address the HTTPS proxy's certificate is for,
# default 127.0.0.1; 10.0.2.2 for the Android emulator, which reaches the host there).
# Users: admin / admin and bob / bob-Photos-2026 (group "family"), to share with.
# Then run: ./gradlew :core:network:testDebugUnitTest -Pphotos.testServer=http://127.0.0.1:<port>
# (push tests also -Pphotos.testPushSink=http://127.0.0.1:8099)
set -eu

ACTION=${1:-start}
PORT=${2:-8089}
IMAGE=${NEXTCLOUD_IMAGE:-nextcloud:33-apache}
NAME=photos-android-test-server
PROXY=photos-android-test-proxy
PUSH=photos-android-test-push
PUSH_PORT=${PUSH_PORT:-8099}
NETWORK=photos-android-test
TLS_PORT=${TLS_PORT:-8443}
TLS_HOST=${TLS_HOST:-127.0.0.1}

if [ "$ACTION" = "stop" ] || [ "$ACTION" = "reset" ]; then
    docker rm -f "$NAME" "$PROXY" "$PUSH" >/dev/null 2>&1 || true
    docker network rm "$NETWORK" >/dev/null 2>&1 || true
    [ "$ACTION" = "stop" ] && exit 0
fi

docker network inspect "$NETWORK" >/dev/null 2>&1 || docker network create "$NETWORK" >/dev/null

if ! docker ps --format '{{.Names}}' | grep -qx "$NAME"; then
    docker rm -f "$NAME" >/dev/null 2>&1 || true
    docker run -d --name "$NAME" --network "$NETWORK" -p "127.0.0.1:$PORT:80" \
        -e SQLITE_DATABASE=nextcloud \
        -e NEXTCLOUD_ADMIN_USER=admin \
        -e NEXTCLOUD_ADMIN_PASSWORD=admin \
        -e NEXTCLOUD_TRUSTED_DOMAINS="127.0.0.1 localhost 10.0.2.2" \
        "$IMAGE" >/dev/null
fi

# Containers from older runs may not be on the network yet.
docker network connect "$NETWORK" "$NAME" >/dev/null 2>&1 || true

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
# The Sharing app's API (Nextcloud 36+) for "Share via Nextcloud" (SH-7); older servers do not have the app.
occ app:enable sharing >/dev/null 2>&1 || true
# The first request of a user copies the sample files (among them the folder "Photos") into the account.
curl -fsS -o /dev/null -u admin:admin -X PROPFIND -H "Depth: 0" "$URL/remote.php/dav/files/admin/"
# EXIF and sizes of the sample photos, for the info pane tests (usually already read while copying).
occ files:scan admin --generate-metadata >/dev/null
# A second user and a group to share albums with (SH-1).
if ! occ user:info bob >/dev/null 2>&1; then
    docker exec -u www-data -e OC_PASS=bob-Photos-2026 "$NAME" \
        php occ user:add --password-from-env --display-name "Bob Example" bob >/dev/null
fi
occ group:add family >/dev/null 2>&1 || true
occ group:adduser family bob >/dev/null 2>&1 || true
# Geotagged photos in Lisbon and Porto for Places and the map (SPEC §7.8): the server names their places in a
# background job, so run the jobs once.
FIXTURES="$(dirname "$0")/fixtures/places"
curl -fsS -o /dev/null -u admin:admin -X MKCOL "$URL/remote.php/dav/files/admin/Photos/Places" 2>/dev/null || true
for photo in lisbon porto; do
    curl -fsS -o /dev/null -u admin:admin -T "$FIXTURES/$photo.jpg" "$URL/remote.php/dav/files/admin/Photos/Places/$photo.jpg"
done
docker exec -u www-data "$NAME" php cron.php >/dev/null 2>&1 || true
# People (PE-1…PE-5): Recognize with faces written into its tables (its recognition is not run).
if [ "${RECOGNIZE:-0}" = "1" ]; then
    "$(dirname "$0")/recognize-faces.sh" "$NAME"
fi
# A stand-in for the push proxy (SPEC §7.21, PushServerIntegrationTest): the server may push to it at
# http://push.internal:9999/ (a local address, so local remote servers are allowed); the tests read what it got
# on port $PUSH_PORT.
occ config:system:set allow_local_remote_servers --value true --type boolean >/dev/null
if ! docker ps --format '{{.Names}}' | grep -qx "$PUSH"; then
    docker rm -f "$PUSH" >/dev/null 2>&1 || true
    docker create --name "$PUSH" --network "$NETWORK" --network-alias push.internal -p "127.0.0.1:$PUSH_PORT:9999" \
        --entrypoint php "$IMAGE" -S 0.0.0.0:9999 /push-sink.php >/dev/null
    docker cp "$(dirname "$0")/push-sink.php" "$PUSH:/push-sink.php" >/dev/null
    docker start "$PUSH" >/dev/null
fi

if ! docker ps --format '{{.Names}}' | grep -qx "$PROXY"; then
    docker rm -f "$PROXY" >/dev/null 2>&1 || true
    # tls internal: a certificate from Caddy's own CA, which Android does not trust
    docker run -d --name "$PROXY" --network "$NETWORK" -p "127.0.0.1:$TLS_PORT:$TLS_PORT" caddy:2 sh -c "
        printf '{\\n default_sni $TLS_HOST\\n}\\nhttps://$TLS_HOST:$TLS_PORT, https://127.0.0.1:$TLS_PORT, https://localhost:$TLS_PORT {\\n bind 0.0.0.0\\n tls internal\\n reverse_proxy $NAME:80\\n}\\n' > /etc/caddy/Caddyfile &&
        caddy run --config /etc/caddy/Caddyfile --adapter caddyfile" >/dev/null
fi
TRIES=0
until curl -fsk "https://127.0.0.1:$TLS_PORT/status.php" >/dev/null 2>&1; do
    TRIES=$((TRIES + 1))
    if [ "$TRIES" -gt 30 ]; then
        echo "The HTTPS proxy did not start." >&2
        docker logs --tail 20 "$PROXY" >&2
        exit 1
    fi
    sleep 1
done

echo "Ready: $URL and https://127.0.0.1:$TLS_PORT (self-signed) (admin / admin), push sink http://127.0.0.1:$PUSH_PORT. Stop with: scripts/test-server.sh stop, start clean with: scripts/test-server.sh reset"
