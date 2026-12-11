/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.benchmark

import android.content.Intent
import android.graphics.Point
import android.os.SystemClock
import android.util.Log
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.UiSelector
import androidx.test.uiautomator.Until
import java.io.ByteArrayOutputStream
import java.util.regex.Pattern

/** The app under test: the qa flavor's benchmark build type (BuildConfig of this module, per flavor). */
const val TARGET_PACKAGE = BuildConfig.TARGET_PACKAGE
private const val MAIN_ACTIVITY = "com.nextcloud.photos.MainActivity"

/** The app's demo extras (com.nextcloud.photos.demo.DemoLaunch). */
private const val EXTRA_ITEMS = "demo_items"
private const val EXTRA_GRID = "demo_grid"

/** The two grids compared in docs/benchmarks/grid-recyclerview-vs-compose.md. */
enum class Grid(val extra: String) {
    RECYCLER_VIEW("recyclerview"),
    COMPOSE("compose"),
}

/** Library sizes of the benchmarks; the instrumentation argument `demoItems` (comma-separated) picks some. */
val LIBRARY_SIZES: List<Int>
    get() = InstrumentationRegistry.getArguments().getString("demoItems")
        ?.split(',')?.mapNotNull { it.trim().toIntOrNull() }
        ?.takeIf { it.isNotEmpty() }
        ?: listOf(SMALL_LIBRARY, LARGE_LIBRARY)

const val SMALL_LIBRARY = 10_000
const val LARGE_LIBRARY = 100_000

/** The grid: the RecyclerView by its view id, the Compose grid by its test tag (TIMELINE_GRID_TAG). */
private const val GRID_ID = "(.*:id/)?timeline_grid"
val GRID: BySelector = By.res(Pattern.compile(GRID_ID))

/** The app's trace section from tapping a photo until its 1024 preview has loaded (ViewerOpenTrace.SECTION). */
const val VIEWER_OPEN_SECTION = "PhotosViewerOpen"

/** Writing 100 000 photos takes minutes on an emulator. */
private const val SEED_TIMEOUT_MS = 900_000L
private const val GRID_TIMEOUT_MS = 30_000L
private const val RETRY_MS = 60_000L
private const val FIND_TIMEOUT_MS = 5_000L
private const val TAG = "PhotosBenchmark"
private const val SETTLE_MS = 600L
private const val PINCH_STEPS = 40

fun demoIntent(items: Int, grid: Grid = Grid.RECYCLER_VIEW): Intent = Intent(Intent.ACTION_MAIN)
    .setClassName(TARGET_PACKAGE, MAIN_ACTIVITY)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    .putExtra(EXTRA_ITEMS, items)
    .putExtra(EXTRA_GRID, grid.extra)

/**
 * Opens the app once with [items] synthetic photos and waits until they show, so that writing the library (seconds for
 * 100 000 photos) never falls into a measurement. Then stops the app.
 */
fun prepareLibrary(items: Int) {
    val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    val extras = "--ei $EXTRA_ITEMS $items --es $EXTRA_GRID ${Grid.RECYCLER_VIEW.extra}"
    val deadline = SystemClock.uptimeMillis() + SEED_TIMEOUT_MS
    device.executeShellCommand("am start -W -n $TARGET_PACKAGE/$MAIN_ACTIVITY $extras")
    while (!device.wait(Until.hasObject(GRID), RETRY_MS)) {
        if (SystemClock.uptimeMillis() > deadline) failWithScreen(device, "The demo library did not show")
        // A fresh emulator's launcher may be "not responding": wait for it, then back to the app, which writes the
        // library only once.
        device.findObject(By.res("android:id/aerr_wait"))?.click()
        device.executeShellCommand("am start -W -n $TARGET_PACKAGE/$MAIN_ACTIVITY $extras")
    }
    device.findObject(By.text("All Photos"))?.click()
    device.executeShellCommand("am force-stop $TARGET_PACKAGE")
}

/** Starts the demo library and waits for the grid, on the All Photos level. */
fun MacrobenchmarkScope.openLibrary(items: Int, grid: Grid = Grid.RECYCLER_VIEW): UiObject2 {
    startActivityAndWait(demoIntent(items, grid))
    return waitForGrid()
}

fun MacrobenchmarkScope.waitForGrid(): UiObject2 {
    if (!device.wait(Until.hasObject(GRID), GRID_TIMEOUT_MS)) failWithScreen(device, "No photo grid")
    device.findObject(By.text("All Photos"))?.let {
        it.click()
        device.waitForIdle()
    }
    return findGrid().also { it.setGestureMargin(device.displayWidth / GESTURE_MARGIN_DIVISOR) }
}

private const val GESTURE_MARGIN_DIVISOR = 5

/** The grid, waiting a moment: while it changes columns, it may briefly be missing from the accessibility tree. */
fun MacrobenchmarkScope.findGrid(): UiObject2 =
    device.wait(Until.findObject(GRID), FIND_TIMEOUT_MS) ?: failWithScreen(device, "No photo grid")

/** Fails with what is on screen in the log, for runs on CI. */
private fun failWithScreen(device: UiDevice, message: String): Nothing {
    val screen = ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
    Log.e(TAG, "$message; on screen:\n$screen")
    error(message)
}

/** Taps a photo in the first column, in the middle of the grid, which opens the viewer. */
fun MacrobenchmarkScope.openFirstPhoto() {
    val bounds = findGrid().visibleBounds
    device.click(bounds.left + bounds.width() / TAP_COLUMN_DIVISOR, bounds.centerY())
}

private const val TAP_COLUMN_DIVISOR = 8

/** Flings the grid and lets it come to rest. */
fun MacrobenchmarkScope.fling(grid: UiObject2, direction: Direction) {
    grid.fling(direction)
    device.waitForIdle()
    SystemClock.sleep(SETTLE_MS)
}

/**
 * A horizontal two-finger pinch over the middle of the grid, from [fromSpan] to [toSpan] of its width (smaller: more
 * columns). 0.6 → 0.36 is about two column steps of the grid's 1.25 zoom step.
 */
fun MacrobenchmarkScope.pinch(fromSpan: Float, toSpan: Float) {
    // The bounds from UiObject2: UiObject's are clipped to the RecyclerView's Compose host on some devices.
    val bounds = findGrid().visibleBounds
    val grid = device.findObject(UiSelector().resourceIdMatches(GRID_ID))
    val y = bounds.centerY()
    val center = bounds.centerX()
    val half = bounds.width() / 2
    grid.performTwoPointerGesture(
        Point(center - (half * fromSpan).toInt(), y),
        Point(center + (half * fromSpan).toInt(), y),
        Point(center - (half * toSpan).toInt(), y),
        Point(center + (half * toSpan).toInt(), y),
        PINCH_STEPS,
    )
    device.waitForIdle()
    SystemClock.sleep(SETTLE_MS)
}
