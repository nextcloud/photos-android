/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Rect
import com.nextcloud.photos.core.ui.TileLocator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The viewer opens out of the tile and closes into the tile of the photo shown then (SPEC §6.2). */
class ViewerTransitionTest {
    private class FakeGrid : TileLocator {
        val tiles = mutableMapOf(1L to Rect(0f, 0f, 100f, 100f))
        val revealed = mutableListOf<Long>()
        val hidden = mutableListOf<Long?>()

        override fun tileBounds(fileId: Long): Rect? = tiles[fileId]

        override fun reveal(fileId: Long) {
            revealed += fileId
            // Scrolled on screen, as the grid does.
            tiles.getOrPut(fileId) { Rect(100f, 0f, 200f, 100f) }
        }

        override fun hide(fileId: Long?) {
            hidden += fileId
        }
    }

    /** One frame per call, 16 ms apart. */
    private object Frames : MonotonicFrameClock {
        private var time = 0L

        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            time += FRAME_NANOS
            return onFrame(time)
        }
    }

    private fun run(block: suspend () -> Unit) = runBlocking(Frames) { block() }

    @Test
    fun opensOutOfTheTileWithTheTileHidden() = run {
        val grid = FakeGrid()
        val transition = ViewerTransition({ grid }, reducedMotion = false)
        transition.open(1L, morph = true)
        assertEquals(Rect(0f, 0f, 100f, 100f), transition.tile)
        assertEquals(1f, transition.progress.value)
        assertTrue(transition.settled)
        // Hidden while the photo flies, shown again once open.
        assertEquals(listOf(1L, null), grid.hidden)
    }

    @Test
    fun closesIntoTheTileOfThePhotoShownThen() = run {
        val grid = FakeGrid()
        val transition = ViewerTransition({ grid }, reducedMotion = false, initialProgress = 1f)
        assertTrue(transition.prepareClose(2L, morph = true))
        assertEquals(listOf(2L), grid.revealed)
        assertEquals(Rect(100f, 0f, 200f, 100f), transition.tile)
        assertFalse("a second close is ignored", transition.prepareClose(2L, morph = true))
        transition.finishClose()
        assertEquals(0f, transition.progress.value)
        assertEquals(listOf(2L, null), grid.hidden)
    }

    @Test
    fun aCancelledBackGestureReturnsToTheViewer() = run {
        val grid = FakeGrid()
        val transition = ViewerTransition({ grid }, reducedMotion = false, initialProgress = 1f)
        transition.prepareClose(1L, morph = true)
        transition.follow(GESTURE)
        assertEquals(1f - GESTURE, transition.progress.value)
        transition.cancelClose()
        assertTrue(transition.settled)
        assertEquals(listOf(1L, null), grid.hidden)
    }

    @Test
    fun reducedMotionAndVideosCrossFade() = run {
        val grid = FakeGrid()
        val reduced = ViewerTransition({ grid }, reducedMotion = true)
        reduced.open(1L, morph = true)
        assertNull(reduced.tile)
        val video = ViewerTransition({ grid }, reducedMotion = false)
        video.open(1L, morph = false)
        assertNull(video.tile)
        assertTrue(grid.hidden.isEmpty())
    }

    @Test
    fun withoutAGridTheViewerFades() = run {
        val transition = ViewerTransition({ null }, reducedMotion = false)
        transition.open(1L, morph = true)
        assertNull(transition.tile)
        assertEquals(1f, transition.progress.value)
    }

    private companion object {
        const val FRAME_NANOS = 16_000_000L
        const val GESTURE = 0.4f
    }
}
