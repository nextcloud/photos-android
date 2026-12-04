/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.util.lerp
import kotlin.math.max
import kotlin.math.min

/**
 * A grid that shows photo tiles, for the transition tile ↔ viewer (SPEC §6.2): the viewer opens out of the tile and
 * closes into the tile of the photo it shows then, as iOS. Coordinates are window pixels.
 */
interface TileLocator {
    /** Where the tile of [fileId] (or of the stack it is in) is on screen, or null when it is not shown. */
    fun tileBounds(fileId: Long): Rect?

    /** Scrolls the grid so that the tile of [fileId] is on screen, when it is not. */
    fun reveal(fileId: Long)

    /** Hides the tile of [fileId] while the photo flies out of it or back in; null shows all tiles. */
    fun hide(fileId: Long?)
}

/** The grids on screen; the last one registered is the one the viewer opened from. Main thread only. */
class TileLocators {
    private val locators = mutableListOf<TileLocator>()

    val current: TileLocator? get() = locators.lastOrNull()

    fun register(locator: TileLocator) {
        locators -= locator
        locators += locator
    }

    fun unregister(locator: TileLocator) {
        locators -= locator
    }
}

/** The app's grids for the tile ↔ viewer transition; the app provides one for all screens. */
val LocalTileLocators = staticCompositionLocalOf { TileLocators() }

/**
 * True for content that something else covers, for example the grid under the viewer: it stays laid out (its scroll
 * position and tile positions are kept for the closing transition) but TalkBack skips it.
 */
val LocalCovered = compositionLocalOf { false }

/**
 * Where the photo is drawn during the transition: drawn content is scaled by [scale] around the origin, then moved by
 * [translation], then clipped to [clip].
 */
data class PhotoFrame(val clip: Rect, val scale: Float, val translation: Offset)

/** The geometry of the tile ↔ viewer transition (SPEC §6.2). */
object PhotoMorph {
    /**
     * The frame at [fraction] (0 = in the tile, 1 = in the viewer) for a photo that the viewer draws at [fitted]: in
     * the tile it is cropped to fill the square as the grid does, in the viewer it is shown whole, moved by [offset]
     * (the photo dragged down to close).
     */
    fun frame(fraction: Float, tile: Rect, fitted: Rect, offset: Offset = Offset.Zero): PhotoFrame {
        if (fitted.width <= 0f || fitted.height <= 0f) return PhotoFrame(fitted, 1f, offset)
        val startScale = max(tile.width / fitted.width, tile.height / fitted.height)
        val scale = lerp(startScale, 1f, fraction)
        val target = fitted.translate(offset)
        val center = lerp(tile.center, target.center, fraction)
        return PhotoFrame(
            clip = lerp(tile, target, fraction),
            scale = scale,
            translation = center - fitted.center * scale,
        )
    }

    /** The rectangle a [width] × [height] photo fills when it is fitted into [container] and centred. */
    fun fit(width: Int, height: Int, container: Rect): Rect {
        if (width <= 0 || height <= 0) return container
        val scale = min(container.width / width, container.height / height)
        val size = Size(width * scale, height * scale)
        return Rect(
            Offset(container.center.x - size.width / 2, container.center.y - size.height / 2),
            size,
        )
    }
}

/**
 * Whether the user turned animations off ("Remove animations", or an animator duration scale of 0): transitions are
 * then cross-fades (SPEC §6.2).
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}
