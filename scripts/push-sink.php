<?php
// SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
// SPDX-License-Identifier: AGPL-3.0-or-later
//
// Stands in for the Nextcloud push proxy in the push integration tests (scripts/test-server.sh): the server posts its
// encrypted notifications to http://push.internal:9999/notifications; every post is kept, one per line, and a GET
// returns them all.
$file = '/tmp/push-sink.txt';
if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    file_put_contents($file, file_get_contents('php://input') . "\n", FILE_APPEND | LOCK_EX);
    header('Content-Type: application/json');
    echo '{"success":true,"unknown":[],"failed":[]}';
} else {
    header('Content-Type: text/plain');
    echo is_file($file) ? file_get_contents($file) : '';
}
