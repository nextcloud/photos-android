/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntSize
import com.nextcloud.photos.core.ui.LocalTileLocators
import com.nextcloud.photos.core.ui.PhotoMorph
import com.nextcloud.photos.core.ui.TileLocator
import com.nextcloud.photos.core.ui.rememberReducedMotion

/**
 * The viewer opening out of the photo's tile and closing into the tile of the photo shown then (SPEC §6.2, as iOS): the
 * photo grows from its square crop in the grid to the whole photo, and the black background fades in. Predictive back
 * and swipe down to close move it back along the same path. Without a tile on screen (another zoom level, the grid
 * scrolled away), for videos and with reduced motion, the viewer cross-fades instead.
 *
 * [progress] is 0 in the tile and 1 when the viewer is open.
 */
@Stable
class ViewerTransition internal constructor(
    private val locator: () -> TileLocator?,
    private val reducedMotion: Boolean,
    initialProgress: Float = 0f,
    tile: Rect? = null,
) {
    internal val progress = Animatable(initialProgress)

    /** The tile in window coordinates, or null to cross-fade. */
    var tile by mutableStateOf(tile)
        internal set

    /** Where the viewer is in the window, to place the tile in it. */
    internal var origin by mutableStateOf(Offset.Zero)

    var closing by mutableStateOf(false)
        private set

    /** Open and not moving: the chrome shows and the photo can be zoomed. */
    val settled: Boolean get() = !closing && progress.value >= 1f

    private var hiddenIn: TileLocator? = null

    /** The bars show while the viewer is open and the photo is not dragged. */
    internal fun showsChrome(chromeVisible: Boolean, dragY: Float): Boolean = chromeVisible && dragY == 0f && settled

    /** Opens out of the tile of [fileId]; [morph] is false for photos that cannot be scaled (videos). */
    suspend fun open(fileId: Long, morph: Boolean) {
        if (progress.value >= 1f) return
        val grid = locator()
        tile = grid?.takeIf { morph && !reducedMotion }?.tileBounds(fileId)
        if (tile != null) hideIn(grid, fileId)
        progress.animateTo(1f, tween(DURATION_MS))
        showTiles()
    }

    /**
     * Gets ready to close into the tile of [fileId]: the grid scrolls it on screen when the viewer paged away from it.
     * Returns false when the viewer is closing already.
     */
    suspend fun prepareClose(fileId: Long, morph: Boolean): Boolean {
        if (closing) return false
        closing = true
        val grid = locator()?.takeIf { morph && !reducedMotion }
        tile = grid?.let {
            it.reveal(fileId)
            // The grid lays out the scrolled rows in the next frame.
            repeat(LAYOUT_FRAMES) { withFrameNanos { } }
            it.tileBounds(fileId)
        }
        if (tile != null) hideIn(grid, fileId)
        return true
    }

    /** Predictive back: the photo follows the gesture towards the tile. */
    suspend fun follow(backProgress: Float) {
        progress.snapTo(1f - backProgress.coerceIn(0f, 1f))
    }

    /** Back to the open viewer, for a cancelled back gesture. */
    suspend fun cancelClose() {
        progress.animateTo(1f, tween(DURATION_MS))
        closing = false
        showTiles()
    }

    /** Lands the photo in its tile (or fades out); the viewer is then removed. */
    suspend fun finishClose() {
        progress.animateTo(0f, tween(DURATION_MS))
        showTiles()
    }

    private fun hideIn(grid: TileLocator?, fileId: Long) {
        hiddenIn = grid
        grid?.hide(fileId)
    }

    private fun showTiles() {
        hiddenIn?.hide(null)
        hiddenIn = null
    }

    companion object {
        /** About as long as the iOS zoom transition. */
        const val DURATION_MS = 300
        private const val LAYOUT_FRAMES = 2
    }
}

@Composable
fun rememberViewerTransition(): ViewerTransition {
    val locators = LocalTileLocators.current
    val reducedMotion = rememberReducedMotion()
    return remember(locators, reducedMotion) { ViewerTransition({ locators.current }, reducedMotion) }
}

/** The black behind the photo: fades in while the viewer opens and while the photo is dragged down. */
internal fun ViewerTransition.backgroundAlpha(dragFade: Float): Float = progress.value * dragFade

/**
 * Draws the pages at the transition's frame: the photo of [photoSize] (null: the tile's shape) between its tile and
 * its place in the viewer, moved down by [dragY] while swiped. Cross-fades without a tile.
 */
internal fun Modifier.viewerTransition(
    transition: ViewerTransition,
    photoSize: () -> IntSize?,
    dragY: () -> Float,
): Modifier = this
    .onGloballyPositioned { transition.origin = it.positionInWindow() }
    .graphicsLayer { alpha = if (transition.tile == null) transition.progress.value else 1f }
    .drawWithContent {
        val fraction = transition.progress.value
        val tile = transition.tile?.translate(-transition.origin)
        if (fraction >= 1f || tile == null) {
            translate(top = dragY()) { this@drawWithContent.drawContent() }
            return@drawWithContent
        }
        val size = photoSize() ?: IntSize(tile.width.toInt(), tile.height.toInt())
        val fitted = PhotoMorph.fit(size.width, size.height, Rect(Offset.Zero, this.size))
        val frame = PhotoMorph.frame(fraction, tile, fitted, Offset(0f, dragY()))
        clipRect(frame.clip.left, frame.clip.top, frame.clip.right, frame.clip.bottom) {
            withTransform({
                translate(frame.translation.x, frame.translation.y)
                scale(frame.scale, frame.scale, pivot = Offset.Zero)
            }) { this@drawWithContent.drawContent() }
        }
    }
