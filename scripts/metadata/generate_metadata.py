#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later
"""
Runs after every Transifex pull of the Nextcloud translation bot (nextcloud/docker-ci, handlePlainTranslations.sh
calls scripts/metadata/generate_metadata.py when it exists), as in nextcloud/android. Two steps:

1. The formal German translation (Transifex de_DE, values-de-rDE) becomes values-de in every module. The bot does
   that itself only for app/; Nextcloud apps use the formal German.
2. The store texts (strings store_short_desc and store_full_desc of app/src/main/res/values*/strings.xml) are
   written to fastlane/metadata/android/<locale>/short_description.txt and full_description.txt for F-Droid and
   Google Play. English (en-US) is the source.

Run it locally with: python3 scripts/metadata/generate_metadata.py
"""
import re
import shutil
import sys
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[2]
APP_RES = ROOT / "app" / "src" / "main" / "res"
METADATA = ROOT / "fastlane" / "metadata" / "android"
SHORT_LIMIT = 80
FULL_LIMIT = 4000
STORE_FILES = {"store_short_desc": "short_description.txt", "store_full_desc": "full_description.txt"}


def formal_german():
    for formal in ROOT.glob("**/src/main/res/values-de-rDE"):
        if "build" in formal.relative_to(ROOT).parts:
            continue
        informal = formal.with_name("values-de")
        if informal.exists():
            shutil.rmtree(informal)
        formal.rename(informal)
        print(f"{formal.relative_to(ROOT)} -> {informal.name}")


def locale(directory):
    """values → en-US, values-pt-rBR → pt-BR, values-b+es+419 → es-419, values-de → de-DE."""
    qualifier = directory[len("values"):].lstrip("-")
    if not qualifier:
        return "en-US"
    if qualifier.startswith("b+"):
        return "-".join(qualifier[2:].split("+"))
    match = re.fullmatch(r"([a-z]{2,3})(?:-r([A-Za-z]{2,3}))?", qualifier)
    if not match:
        return None
    language, region = match.groups()
    if region:
        return f"{language}-{region}"
    return "de-DE" if language == "de" else language


def clean(text, limit):
    text = (text or "").replace("\\'", "'").replace('\\"', '"').replace("\\n", "\n").strip()
    text = "\n".join(line.strip() for line in text.split("\n"))
    if len(text) > limit:
        print(f"  too long ({len(text)} > {limit}), skipped", file=sys.stderr)
        return None
    return text + "\n"


def store_texts():
    for strings in sorted(APP_RES.glob("values*/strings.xml")):
        target = locale(strings.parent.name)
        if target is None:
            continue
        root = ElementTree.parse(strings).getroot()
        for name, filename in STORE_FILES.items():
            element = root.find(f'string[@name="{name}"]')
            if element is None:
                continue
            limit = SHORT_LIMIT if name == "store_short_desc" else FULL_LIMIT
            text = clean("".join(element.itertext()), limit)
            if text is None:
                continue
            path = METADATA / target / filename
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8")
            print(f"{path.relative_to(ROOT)}")


if __name__ == "__main__":
    formal_german()
    store_texts()
