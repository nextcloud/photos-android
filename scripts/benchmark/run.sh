#!/bin/sh
# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later
#
# Runs the Macrobenchmarks of SPEC §13 on the connected device or emulator (adb) and checks the budgets, or records the
# Baseline Profile. No server needed: the app opens its synthetic demo library (benchmark build types only).
#
#   scripts/benchmark/run.sh [startup|grid|viewer|all|profile] [library size]
#
#   startup   cold and warm start to the cached timeline (default 100000 photos)
#   grid      flinging and pinching the photo grid (default 100000 photos)
#   viewer    tap → viewer shows the 1024 preview
#   all       the three above (default)
#   profile   records the Baseline Profile and copies it to app/src/main/baselineProfiles/baseline-prof.txt
#
# The budgets are for a mid-range phone (Pixel 7a class, SPEC §13): on a physical device the script fails when one is
# exceeded; on an emulator it only prints them (software rendering is far slower than a phone).
# Results: benchmark/build/outputs/connected_android_test_additional_output/ (JSON and Perfetto traces).
set -eu

cd "$(dirname "$0")/../.."
what="${1:-all}"
items="${2:-100000}"
gradle="./gradlew --console=plain"
suppress="-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR,LOW-BATTERY"
results="benchmark/build/outputs/connected_android_test_additional_output"

if ! adb get-state >/dev/null 2>&1; then
  echo "No device: connect a phone with USB debugging or start an emulator." >&2
  exit 1
fi

if [ "$what" = profile ]; then
  $gradle :app:generateQaReleaseBaselineProfile $suppress
  cp app/src/qaRelease/generated/baselineProfiles/baseline-prof.txt app/src/main/baselineProfiles/baseline-prof.txt
  echo "Updated app/src/main/baselineProfiles/baseline-prof.txt; commit it."
  exit 0
fi

case "$what" in
  startup) classes=StartupBenchmark ;;
  grid) classes=GridBenchmark ;;
  viewer) classes=ViewerBenchmark ;;
  all) classes=StartupBenchmark,GridBenchmark,ViewerBenchmark ;;
  *) echo "Unknown benchmark: $what (startup, grid, viewer, all or profile)" >&2; exit 2 ;;
esac
class_args=""
for class in $(echo "$classes" | tr ',' ' '); do
  class_args="${class_args:+$class_args,}com.nextcloud.photos.benchmark.$class"
done

rm -rf "$results"
$gradle :benchmark:connectedQaBenchmarkReleaseAndroidTest $suppress \
  -Pandroid.testInstrumentationRunnerArguments.class="$class_args" \
  -Pandroid.testInstrumentationRunnerArguments.demoItems="$items"

enforce="--enforce"
if [ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1 ] || \
   adb shell getprop ro.product.model | grep -qi -e sdk -e emulator; then
  echo "Emulator: the budgets are printed, not enforced."
  enforce=""
fi
python3 scripts/benchmark/check-budgets.py $enforce "$results"
