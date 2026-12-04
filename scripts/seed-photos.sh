#!/bin/sh
# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later
#
# Fills the dev server (dev-server.sh) with generated photos, to try the app with a large library: COUNT photos
# (default 20000), each with an EXIF capture date. They go to admin's folder "Photos/Seed" and are indexed with their
# metadata. Needs Python 3 with Pillow. Running it again adds another set.
#
#   scripts/seed-photos.sh [count] [seed] [spread|day]
#
# spread  (default) over the last ten years, most days with a few photos and some with hundreds (bursts, trips)
# day     all on one day a month ago, as after importing many files without a capture date
set -eu

COUNT=${1:-20000}
SEED=${2:-$(date +%s)}
MODE=${3:-spread}
NAME=photos-android-dev-server
TARGET=/var/www/html/data/admin/files/Photos/Seed/$SEED
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

python3 - "$WORK" "$COUNT" "$SEED" "$MODE" <<'EOF'
import os, random, sys
from datetime import datetime, timedelta
from PIL import Image, ImageDraw

out, count, seed, mode = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), sys.argv[4]
rng = random.Random(seed)
now = datetime.now().replace(microsecond=0)
made = 0
while made < count:
    if mode == "day":
        day, size = now - timedelta(days=30), count
    else:
        day = now - timedelta(days=rng.randrange(3650))
        # Most days a handful, one in fifty a big day.
        size = rng.randrange(150, 500) if rng.random() < 0.02 else rng.randrange(1, 12)
    for _ in range(min(size, count - made)):
        taken = day.replace(hour=rng.randrange(7, 22), minute=rng.randrange(60), second=rng.randrange(60))
        hue = rng.randrange(360)
        image = Image.new("HSV", (640, 480), (hue * 255 // 360, 140, 200)).convert("RGB")
        ImageDraw.Draw(image).text((20, 20), taken.isoformat(" "), fill=(255, 255, 255))
        exif = Image.Exif()
        stamp = taken.strftime("%Y:%m:%d %H:%M:%S")
        exif[0x0132] = stamp
        exif.get_ifd(0x8769)[0x9003] = stamp  # DateTimeOriginal
        path = os.path.join(out, f"IMG_{seed}_{made:06d}.jpg")
        image.save(path, "JPEG", quality=70, exif=exif)
        os.utime(path, (taken.timestamp(), taken.timestamp()))
        made += 1
EOF

docker exec "$NAME" mkdir -p "$TARGET"
docker cp "$WORK/." "$NAME:$TARGET/"
docker exec "$NAME" chown -R www-data:www-data /var/www/html/data/admin/files/Photos
# A scan of the whole account; a scan of the new folder alone does not find the files. Takes a few minutes.
docker exec -u www-data "$NAME" php occ files:scan admin --generate-metadata
