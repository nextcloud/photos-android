#!/usr/bin/env bash

# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later

# Called by the shared analysis workflow (android-config) with:
#   <branch> <log username> <log password> <run number> <pr number>
# Runs the static checks and the unit and Roborazzi screenshot tests. The arguments are accepted for compatibility; results are reported through the job status.
set -euo pipefail

cd "$(dirname "$0")/../.."

# detekt 1.23 cannot run on JDK 25 (the CI default); GitHub runners also provide JDK 21.
if [ -n "${JAVA_HOME_21_X64:-}" ]; then
    export JAVA_HOME="$JAVA_HOME_21_X64"
fi

./gradlew --console=plain --no-configuration-cache \
    spotlessCheck \
    detekt \
    lintGenericDebug \
    lintGplayDebug \
    verifyRoborazziGenericDebug \
    verifyRoborazziDebug \
    :core:model:test
