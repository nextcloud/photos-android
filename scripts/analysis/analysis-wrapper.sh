#!/usr/bin/env bash

# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later

# Called by the shared analysis workflow (android-config) with:
#   <branch> <log username> <log password> <run number> <pr number>
# Runs the static checks and the unit and Roborazzi screenshot tests. The arguments are accepted for compatibility; results are reported through the job status.
set -euo pipefail

cd "$(dirname "$0")/../.."

# Two runs, so lint and the Robolectric tests do not hold memory at the same time: the runners have killed the Gradle
# daemon (and cancelled the job) when both ran together. The tests run one module at a time for the same reason: the
# Robolectric test JVMs of two modules at once were too much.
./gradlew --console=plain --no-configuration-cache \
    spotlessCheck \
    detekt \
    lintGenericDebug \
    lintGplayDebug \
    lintDebug

./gradlew --console=plain --no-configuration-cache --max-workers=1 \
    verifyRoborazziGenericDebug \
    verifyRoborazziDebug \
    testDebugUnitTest \
    :wear:verifyRoborazziGplayDebug \
    :core:model:test
