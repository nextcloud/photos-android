/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.RgbMatrix
import com.nextcloud.photos.core.domain.films.FilmLook
import com.nextcloud.photos.core.model.MediaItem

/**
 * A Live Photo's or an Android motion photo's motion in a memory film (as iOS: muted, for its motion's length, then
 * the still goes on): [onError] when it cannot play (the still shows).
 */
fun interface FilmMotion {
    @Composable
    fun Content(item: MediaItem, playing: Boolean, onError: () -> Unit)

    companion object {
        /** No motion (previews, tests): Live Photos show as stills. */
        val None = FilmMotion { _, _, _ -> }
    }
}

/**
 * The look's colours for the film's clips in the player (as iOS `FilmLookFilter.videoComposition`): the same 3 × 4
 * colour matrix as the pictures, as a Media3 effect on the GPU; none when the look keeps colours.
 */
@OptIn(UnstableApi::class)
fun filmVideoEffects(look: FilmLook): List<Effect> {
    if (!look.gradesColour) return emptyList()
    val matrix = colourMatrix4x4(look)
    return listOf(RgbMatrix { _, _ -> matrix })
}

/**
 * The look's 3 × 4 matrix (RGB and an offset, 0…1) as Media3's 4 × 4 column-major RGBA matrix: the offset rides on
 * alpha, which is 1 in a video frame; alpha stays.
 */
internal fun colourMatrix4x4(look: FilmLook): FloatArray {
    val m = look.colourMatrix
    val values = FloatArray(SIDE * SIDE)
    for (row in 0 until RGB) {
        for (column in 0 until SIDE) values[column * SIDE + row] = m[row][column].toFloat()
    }
    values[SIDE * SIDE - 1] = 1f
    return values
}

private const val SIDE = 4
private const val RGB = 3
