#!/bin/sh
# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later
#
# Installs the Recognize app on a test server made by scripts/test-server.sh and gives admin's sample photos faces of
# two people, for the people tests (SPEC §7.9). Recognize's face recognition is not run (it needs its models and
# minutes of CPU): the faces are written into its tables, as it would have found them. Needs the app store.
#
#   scripts/recognize-faces.sh [container]
#
# Afterwards admin has "Anna" (faces in "Nextcloud community.jpg" and "Library.jpg"), an unnamed person (faces in
# "Nextcloud community.jpg" and "Steps.jpg") and an unassigned face in "Gorilla.jpg". Running it again starts over.
set -eu

NAME=${1:-photos-android-test-server}

occ() { docker exec -u www-data "$NAME" php occ "$@"; }
occ app:list --shipped=false 2>/dev/null | grep -q "recognize:" || occ app:install recognize >/dev/null
occ app:enable recognize >/dev/null

docker exec -u www-data "$NAME" php -r '
$config = [];
require "/var/www/html/config/config.php";
if (($CONFIG["dbtype"] ?? "sqlite") !== "sqlite3" && ($CONFIG["dbtype"] ?? "sqlite") !== "sqlite") {
    fwrite(STDERR, "Only the SQLite test server is supported\n");
    exit(1);
}
$prefix = $CONFIG["dbtableprefix"] ?? "oc_";
$db = new PDO("sqlite:" . $CONFIG["datadirectory"] . "/" . ($CONFIG["dbname"] ?? "owncloud") . ".db");
$db->setAttribute(PDO::ATTR_ERRMODE, PDO::ERRMODE_EXCEPTION);
$file = $db->prepare("SELECT fileid FROM {$prefix}filecache WHERE path = ?");
$id = function ($name) use ($file) {
    $file->execute(["files/Photos/" . $name]);
    $fileId = $file->fetchColumn();
    if ($fileId === false) { fwrite(STDERR, "Missing sample photo $name\n"); exit(1); }
    return (int)$fileId;
};
$db->exec("DELETE FROM {$prefix}recognize_face_detections WHERE user_id = \"admin\"");
$db->exec("DELETE FROM {$prefix}recognize_face_clusters WHERE user_id = \"admin\"");
$db->exec("INSERT INTO {$prefix}recognize_face_clusters (id, title, user_id) VALUES (1, \"Anna\", \"admin\"), (2, \"\", \"admin\")");
$vector = json_encode(array_fill(0, 128, 0.1));
$insert = $db->prepare("INSERT INTO {$prefix}recognize_face_detections (id, user_id, file_id, x, y, height, width, face_vector, cluster_id) VALUES (?, \"admin\", ?, ?, ?, ?, ?, ?, ?)");
foreach ([
    [1, "Nextcloud community.jpg", 0.1, 0.2, 0.2, 0.15, 1],
    [2, "Library.jpg", 0.4, 0.3, 0.25, 0.2, 1],
    [3, "Nextcloud community.jpg", 0.6, 0.2, 0.2, 0.15, 2],
    [4, "Steps.jpg", 0.3, 0.3, 0.3, 0.3, 2],
    [5, "Gorilla.jpg", 0.35, 0.1, 0.4, 0.3, -1],
] as [$detection, $name, $x, $y, $height, $width, $cluster]) {
    $insert->execute([$detection, $id($name), $x, $y, $height, $width, $vector, $cluster]);
}
'
echo "Recognize faces ready on $NAME"
