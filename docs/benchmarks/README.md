<!--
  - SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
  - SPDX-License-Identifier: AGPL-3.0-or-later
-->
# Benchmarks and performance budgets

The `:benchmark` module holds the Macrobenchmarks and the Baseline Profile generator of SPEC §13. They open the app's
synthetic demo library (`demo_items=N`, only in the benchmark build types), so no server is needed.

| Benchmark | Measures | Budget (SPEC §13) |
|---|---|---|
| `StartupBenchmark` | cold and warm start to the cached timeline (`timeToFullDisplayMs`, `ReportDrawn` in the library), with and without the Baseline Profile | cold, with profile: median < 1000 ms (100 000 photos) |
| `GridBenchmark` | flinging and pinching the photo grid (`FrameTimingMetric`, `MemoryUsageMetric`), RecyclerView and Compose grids ([comparison](grid-recyclerview-vs-compose.md)) | `frameDurationCpuMs` P95 < 8 ms (120 Hz); anonymous RSS < 300 MB (Macrobenchmark has no PSS) |
| `ViewerBenchmark` | tap → the viewer has the photo's 1024 preview: the app's async trace section `PhotosViewerOpen` (`ViewerOpenTrace`), opened twice per iteration (disk cache, then memory cache) | `PhotosViewerOpenMaxMs` median < 150 ms |
| `BaselineProfileGenerator` | records the Baseline Profile: start, fling, pinch, viewer, zoom levels | — |

The budgets live in [`scripts/benchmark/check-budgets.py`](../../scripts/benchmark/check-budgets.py), which reads the
`*-benchmarkData.json` results and prints a table.

## Running

On a phone with USB debugging (or an emulator):

```sh
scripts/benchmark/run.sh            # all benchmarks with 100 000 photos, then the budgets
scripts/benchmark/run.sh viewer     # one of startup, grid, viewer
scripts/benchmark/run.sh grid 10000 # another library size
scripts/benchmark/run.sh profile    # records the Baseline Profile into app/src/main/baselineProfiles/
```

On a physical device the script fails when a budget is exceeded. The budgets are for a mid-range phone (Pixel 7a
class); on slower phones or an emulator the table is for information only.

## CI

[`.github/workflows/benchmark.yml`](../../.github/workflows/benchmark.yml) runs the benchmarks and the profile generator
on an emulator for every push to `main`, nightly, and on pull requests with the label `benchmark`. The runners have no
GPU, so frames are rendered in software and the numbers are far above a phone's: the job summary shows the budget
table for comparing runs, without failing. The recorded profile is in the `benchmark-baseline-profile` artifact; copy
its `baseline-prof.txt` to `app/src/main/baselineProfiles/` when the UI changed a lot.

There is no startup profile (DEX layout optimisation): it needs a minified (R8) release build, and release builds are
not minified yet.
