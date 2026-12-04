/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.benchmark

import android.os.SystemClock
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records the Baseline Profile (SPEC §13): start, the photo grid (fling, pinch between column counts), opening the
 * viewer and paging in it, and the zoom levels, on the RecyclerView grid. Run with
 * `./gradlew :app:generateQaReleaseBaselineProfile`, then copy
 * app/src/qaRelease/generated/baselineProfiles/baseline-prof.txt to app/src/main/baselineProfiles/ (all flavors).
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Before
    fun prepare() = prepareLibrary(SMALL_LIBRARY)

    @Test
    fun generate() = rule.collect(packageName = TARGET_PACKAGE) {
        pressHome()
        var grid = openLibrary(SMALL_LIBRARY)
        fling(grid, Direction.DOWN)
        fling(grid, Direction.DOWN)
        fling(grid, Direction.UP)
        // More columns (month headers from 6), then back.
        pinch(fromSpan = 0.6f, toSpan = 0.36f)
        pinch(fromSpan = 0.36f, toSpan = 0.6f)

        // The viewer: open a photo, page, close.
        grid = waitForGrid()
        val bounds = grid.visibleBounds
        device.click(bounds.left + bounds.width() / TAP_COLUMN_DIVISOR, bounds.centerY())
        SystemClock.sleep(VIEWER_MS)
        device.swipe(
            device.displayWidth * SWIPE_FROM / SWIPE_DIVISOR,
            device.displayHeight / 2,
            device.displayWidth * SWIPE_TO / SWIPE_DIVISOR,
            device.displayHeight / 2,
            SWIPE_STEPS,
        )
        SystemClock.sleep(VIEWER_MS)
        device.pressBack()
        device.wait(Until.hasObject(GRID), VIEWER_MS)

        // The zoom levels, then back to all photos.
        for (level in listOf("Years", "Months", "Days", "All Photos")) {
            device.findObject(By.text(level))?.click()
            device.waitForIdle()
            SystemClock.sleep(VIEWER_MS)
        }
    }

    private companion object {
        const val TAP_COLUMN_DIVISOR = 8
        const val VIEWER_MS = 1_500L
        const val SWIPE_FROM = 4
        const val SWIPE_TO = 1
        const val SWIPE_DIVISOR = 5
        const val SWIPE_STEPS = 20
    }
}
