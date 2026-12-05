/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Start to the cached timeline (SPEC §13: < 1.0 s on a Pixel 7a with 100 000 items), cold and warm, without and with
 * the Baseline Profile. timeToFullDisplay is when the photos show (ReportDrawn in the library).
 */
@RunWith(Parameterized::class)
class StartupBenchmark(private val mode: StartupMode, private val compilation: String) {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Before
    fun prepare() = prepareLibrary(LIBRARY_SIZES.max())

    @Test
    fun startup() = rule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = when (compilation) {
            NONE -> CompilationMode.None()
            else -> CompilationMode.Partial(BaselineProfileMode.Require)
        },
        startupMode = mode,
        iterations = ITERATIONS,
        setupBlock = { pressHome() },
    ) {
        startActivityAndWait(demoIntent(LIBRARY_SIZES.max()))
        waitForGrid()
    }

    companion object {
        private const val ITERATIONS = 10
        private const val NONE = "None"
        private const val BASELINE_PROFILE = "BaselineProfile"

        @JvmStatic
        @Parameterized.Parameters(name = "{0}_{1}")
        fun parameters(): List<Array<Any>> = listOf(StartupMode.COLD, StartupMode.WARM).flatMap { mode ->
            listOf(NONE, BASELINE_PROFILE).map { arrayOf(mode, it) }
        }
    }
}
