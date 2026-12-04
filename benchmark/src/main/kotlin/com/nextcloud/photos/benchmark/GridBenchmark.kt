/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.uiautomator.Direction
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * The photo grid (SPEC §6.4, §13): flinging through the timeline and pinching between column counts, for the
 * RecyclerView grid and the experimental Compose LazyVerticalGrid, with 10 000 and 100 000 photos
 * (docs/benchmarks/grid-recyclerview-vs-compose.md).
 *
 * Both grids are compiled fully ahead of time (CompilationMode.Full), so that the comparison does not depend on how
 * much of each the Baseline Profile covers. Each iteration starts the app anew on All Photos with 4 columns at the top.
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(Parameterized::class)
class GridBenchmark(private val grid: Grid, private val items: Int) {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Before
    fun prepare() = prepareLibrary(items)

    /** Three flings down and three back up. */
    @Test
    fun fling() = measure {
        val view = device.findObject(GRID)
        repeat(FLINGS) { fling(view, Direction.DOWN) }
        repeat(FLINGS) { fling(view, Direction.UP) }
    }

    /** 4 → 6 → 8 → 6 → 4 columns, crossing from day to month headers and back. */
    @Test
    fun pinch() = measure {
        pinch(fromSpan = PINCH_WIDE, toSpan = PINCH_NARROW)
        pinch(fromSpan = PINCH_WIDE, toSpan = PINCH_NARROW)
        pinch(fromSpan = PINCH_NARROW, toSpan = PINCH_WIDE)
        pinch(fromSpan = PINCH_NARROW, toSpan = PINCH_WIDE)
    }

    private fun measure(block: androidx.benchmark.macro.MacrobenchmarkScope.() -> Unit) = rule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric(), MemoryUsageMetric(MemoryUsageMetric.Mode.Max)),
        compilationMode = CompilationMode.Full(),
        // Not StartupMode.COLD: that kills the app after setupBlock.
        startupMode = null,
        iterations = ITERATIONS,
        setupBlock = {
            killProcess()
            openLibrary(items, grid)
        },
        measureBlock = block,
    )

    companion object {
        private const val ITERATIONS = 8
        private const val FLINGS = 3
        private const val PINCH_WIDE = 0.6f
        private const val PINCH_NARROW = 0.36f

        @JvmStatic
        @Parameterized.Parameters(name = "{0}_{1}")
        fun parameters(): List<Array<Any>> = LIBRARY_SIZES.flatMap { items ->
            Grid.entries.map { arrayOf(it, items) }
        }
    }
}
