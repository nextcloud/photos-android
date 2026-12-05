<!--
  - SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
  - SPDX-License-Identifier: AGPL-3.0-or-later
-->
# Photo grid: RecyclerView vs. Compose `LazyVerticalGrid`

SPEC §2 ("UI toolkit") and §6.4 chose a `RecyclerView` hosted in Compose for the timeline grid, for scroll performance
with 100 000 items, without measuring it. This page measures it against a Compose `LazyVerticalGrid` with the same data
and the same Coil tiles. **All numbers come from an emulator on a CI runner without a GPU. They are not device numbers.**
Use them only to compare the two grids with each other, not to check the §13 budgets.

## Method

- **App:** the `qa` flavor, build type `benchmarkRelease` (release-like: not debuggable, signed with the debug key),
  added by the `androidx.baselineprofile` plugin. Only the benchmark build types (`BuildConfig.DEMO_MODE`) read the
  launch extras below.
- **Data:** `demo_items=N` opens a synthetic library of N photos (`core/data/demo`): ten years, random gaps (days with
  none up to dozens of photos), real BlurHashes, every 31st photo a favourite, all photos (no videos or motion photos).
  The previews are JPEGs drawn on the device by an OkHttp interceptor behind Coil (48 shades per size). Coil fetches,
  caches and decodes them as it would with a server, but without network. The demo account is never synced.
- **Grids:** `demo_grid=compose` replaces the RecyclerView of "All photos" with `LazyTimelineGrid`
  (`feature/library/grid`). It has the same `GridItem` list, the same tiles (`NextcloudPreviewImage` with the same
  request and BlurHash), day/month headers as full-span items, the favourite badge, and pinch between 3 and 9 columns
  that keeps the photo under the fingers in place. It has no selection, keyboard, mouse, scrubber or viewer
  transition. The RecyclerView grid is the production one, unchanged.
- **Benchmarks** (`:benchmark`, Macrobenchmark 1.5): `GridBenchmark.fling` does three flings down and three up.
  `GridBenchmark.pinch` goes 4 → 6 → 8 → 6 → 4 columns, crossing from day to month headers and back. Each test runs
  8 iterations. Each iteration starts the app anew on All Photos with 4 columns at the top. Both grids are compiled
  ahead of time (`CompilationMode.Full`), so Baseline Profile coverage does not favour either one. Metrics:
  `FrameTimingMetric` and `MemoryUsageMetric(Max)`.
- **Device:** `.github/workflows/benchmark.yml` on `ubuntu-24.04` with KVM, Android 14 (API 34) `google_apis` x86_64
  emulator, Pixel 6 profile, 4 cores, 4 GB RAM, SwiftShader (software) rendering, run with
  `androidx.benchmark.suppressErrors=EMULATOR,LOW-BATTERY`. The screen is set to 540 × 1200 at 210 dpi. That is the
  same layout as a Pixel 6 (411 dp wide, 4 columns ≈ 103 dp) with a quarter of the pixels. At the full 1080 × 2400,
  software rendering kept every frame above 90 ms for both grids. The 10 000 and 100 000 runs are separate jobs, so
  separate runners. Within a job both grids run on the same emulator, one after the other.
- **Run:** [actions run 47433384635](https://github.com/nextcloud/photos-android/actions/runs/47433384635), commit
  5e6d844. Raw JSON: the `benchmark-grid-10k`, `benchmark-grid-100k` and `benchmark-startup` artifacts.

## Results

Frame times in ms, over all frames of all 8 iterations. A frame is janky when `frameOverrunMs` > 0, meaning it missed
its deadline (60 Hz on the emulator). Memory is the median over the iterations of the highest value during the
iteration.

### Fling (3 × down, 3 × up)

| Items | Grid | frameDurationCpuMs P50 / P90 / P95 / P99 | frameOverrunMs P50 / P90 / P95 / P99 | Janky frames | Frames / iteration | Java heap max | RSS anon max |
|---|---|---|---|---|---|---|---|
| 10 000 | RecyclerView | 59.3 / 73.3 / 78.7 / 94.8 | 65.1 / 85.5 / 92.1 / 111.6 | 98 % (2732 / 2782) | 346 | 27 MB | 154 MB |
| 10 000 | Compose | 58.4 / 71.7 / 75.6 / 85.6 | 64.1 / 83.7 / 90.1 / 105.7 | 98 % (2595 / 2636) | 319 | 29 MB | 149 MB |
| 100 000 | RecyclerView | 54.5 / 72.0 / 78.3 / 91.4 | 59.0 / 82.5 / 91.1 / 110.5 | 99 % (2842 / 2869) | 364 | 92 MB | 254 MB |
| 100 000 | Compose | 53.1 / 69.5 / 75.3 / 88.9 | 57.2 / 80.2 / 88.3 / 105.3 | 99 % (2798 / 2826) | 348 | 97 MB | 242 MB |

Per-iteration P50 (fling, 100 000): RecyclerView 52.6–56.2 ms, Compose 52.5–54.9 ms. At 10 000: 57.7–63.1 ms and
56.0–60.2 ms.

### Pinch (4 → 6 → 8 → 6 → 4 columns)

| Items | Grid | frameDurationCpuMs P50 / P90 / P95 / P99 | frameOverrunMs P50 / P90 / P95 / P99 | Janky frames | Frames / iteration | Java heap max | RSS anon max |
|---|---|---|---|---|---|---|---|
| 10 000 | RecyclerView | 40.8 / 81.9 / 92.8 / 110.1 | 28.1 / 71.6 / 78.5 / 96.9 | 87 % (151 / 174) | 22 | 43 MB | 187 MB |
| 10 000 | Compose | 41.7 / 84.1 / 93.7 / 104.4 | 39.3 / 87.9 / 103.4 / 121.5 | 91 % (240 / 264) | 34 | 61 MB | 228 MB |
| 100 000 | RecyclerView | 46.9 / 76.8 / 94.4 / 106.4 | 35.2 / 77.2 / 85.0 / 107.7 | 94 % (160 / 171) | 22 | 156 MB | 413 MB |
| 100 000 | Compose | 30.5 / 80.0 / 84.4 / 91.3 | 32.2 / 80.9 / 91.7 / 105.5 | 96 % (150 / 157) | 20 | 191 MB | 439 MB |

The pinch runs draw only about 20–35 frames per iteration. Their per-iteration P50 spreads widely (RecyclerView
28.8–56.7 ms at 10 000; Compose 25.5–40.2 ms at 100 000), so differences of 10 ms are within noise.

### Startup with 100 000 items (same run, RecyclerView grid)

Median (min–max) over 10 iterations, in ms. Time to full display is when the photos show (`ReportDrawn` in the
library).

| Start | Compilation | timeToInitialDisplayMs | timeToFullDisplayMs |
|---|---|---|---|
| Cold | None | 682 (585–775) | 4495 (4265–4992) |
| Cold | Baseline Profile | 756 (709–895) | 4359 (4067–4483) |
| Warm | None | 250 (183–315) | 2355 (2281–3629) |
| Warm | Baseline Profile | 206 (127–262) | 2232 (2176–2399) |

## Reading the numbers

- **Fling: no difference that this setup can measure.** Compose is 1–3 % lower at every percentile, for both library
  sizes. That is smaller than the spread between iterations and between runners. The emulator renders in software, so
  every frame takes 50–60 ms on the CPU for both grids, and 98–99 % of frames miss the 16.7 ms deadline. The cost that
  differs between the toolkits (binding or composing tiles, layout) is hidden behind rasterising the frame.
- **Pinch: no clear winner.** At 100 000 items Compose has the lower P50, and at 10 000 items it has more janky frames
  and a higher overrun. With about 20 frames per iteration the spread is too large to rank them.
- **Memory:** about the same while flinging (within 5 MB of heap). While pinching the Compose grid peaked 18–35 MB
  higher in heap and 26–41 MB higher in RSS. It keeps the compositions of both column counts while it regroups.
- **Library size:** going from 10 000 to 100 000 items does not slow the fling for either grid. Both only lay out what
  is on screen. It costs 65–70 MB of Java heap for the timeline list, the same for both.
- **Startup is far from the §13 budget, for a reason that is not the grid.** Cold start to the photos takes about
  4.4 s on the emulator with 100 000 items. Most of it goes to reading the whole index and building all sections before
  the first frame of the grid. That cost is the same for either grid. The Baseline Profile saves about 3 % of time to
  full display (4495 → 4359 ms cold, 2355 → 2232 ms warm) and 18 % of warm time to initial display (250 → 206 ms).
  Cold time to initial display came out higher with the profile (682 → 756 ms); on an emulator that is noise.

## Recommendation

**Keep the RecyclerView (SPEC §2, §6.4 unchanged). On the emulator the comparison is inconclusive, not a win for either
grid.** The Compose grid is no slower in these runs, but it has none of what the production grid needed extra work for:
drag-to-select, keyboard cursor, mouse hover and drag out, the scrubber, the viewer transition, video duration
probing. A switch would rewrite all of that, and nothing measured here pays for it. What would make a switch worth
reconsidering is a real device result like this: the Compose grid clearly ahead on P95/P99 frame time while
fling-scrolling 100 000 items.

**What would settle it:** the same `GridBenchmark` on a Pixel 7a class phone (120 Hz, GPU rendering, the §13 reference
device):

```sh
./gradlew :benchmark:connectedQaBenchmarkReleaseAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.nextcloud.photos.benchmark.GridBenchmark
```

Compare `frameDurationCpuMs` P95/P99 and the janky-frame share at 100 000 items against the §13 budget (P95 < 8 ms).
With a GPU the per-frame cost of binding or composing tiles is no longer hidden behind rasterising. If one grid is
clearly ahead there, at least 10 % on P95 over two runs, that decides it. Otherwise the RecyclerView stays.

Independent of the grid, startup with 100 000 items needs work to reach the < 1 s budget: show the first screen before
the whole timeline is built (paging, or sections built incrementally).
