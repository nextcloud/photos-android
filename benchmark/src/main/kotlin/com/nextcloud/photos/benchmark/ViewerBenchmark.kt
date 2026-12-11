/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.benchmark

import android.os.SystemClock
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.uiautomator.Until
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Tap → the viewer shows the photo's 1024 preview (SPEC §13: < 150 ms when cached). The app traces it as the async
 * section [VIEWER_OPEN_SECTION] (com.nextcloud.photos.images.ViewerOpenTrace), from the tap until Coil has the preview.
 *
 * Each iteration starts the app anew on All Photos and opens the same photo twice: the first time its preview comes
 * from Coil's disk cache (in the very first iteration it is drawn on the device by the demo library, as a download
 * would be, without network), the second time from the memory cache. `PhotosViewerOpenMaxMs` is therefore the disk
 * case, `PhotosViewerOpenMinMs` the memory one; both are "cached" in the sense of §13.
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(Parameterized::class)
class ViewerBenchmark(private val compilation: String) {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Before
    fun prepare() = prepareLibrary(SMALL_LIBRARY)

    @Test
    fun open() = rule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(
            TraceSectionMetric(VIEWER_OPEN_SECTION, TraceSectionMetric.Mode.Min),
            TraceSectionMetric(VIEWER_OPEN_SECTION, TraceSectionMetric.Mode.Max),
            FrameTimingMetric(),
        ),
        compilationMode = when (compilation) {
            NONE -> CompilationMode.None()
            else -> CompilationMode.Partial()
        },
        startupMode = null,
        iterations = ITERATIONS,
        setupBlock = {
            killProcess()
            openLibrary(SMALL_LIBRARY)
        },
    ) {
        repeat(2) {
            openFirstPhoto()
            SystemClock.sleep(VIEWER_SETTLE_MS)
            device.pressBack()
            device.wait(Until.hasObject(GRID), VIEWER_SETTLE_MS)
            device.waitForIdle()
        }
    }

    companion object {
        private const val ITERATIONS = 10
        private const val VIEWER_SETTLE_MS = 1_500L
        private const val NONE = "None"
        private const val BASELINE_PROFILE = "BaselineProfile"

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun parameters(): List<Array<Any>> = listOf(NONE, BASELINE_PROFILE).map { arrayOf(it) }
    }
}
