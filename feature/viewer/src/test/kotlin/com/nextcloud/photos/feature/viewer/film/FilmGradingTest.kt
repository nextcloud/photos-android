/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import com.nextcloud.photos.core.domain.films.look
import com.nextcloud.photos.core.model.FilmStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The clips' colours in the player (as iOS `FilmLookFilter.videoComposition`): the look's matrix as Media3's. */
class FilmGradingTest {
    @Test
    fun theMatrixMapsColoursAsThePicturesLook() {
        val look = FilmStyle.BLACK_AND_WHITE.look
        val matrix = colourMatrix4x4(look)
        val rgb = doubleArrayOf(0.8, 0.2, 0.1)
        // Media3 multiplies the column-major matrix with (r, g, b, 1).
        for (row in 0 until 3) {
            val media3 = (0 until 3).sumOf { matrix[it * 4 + row] * rgb[it] } + matrix[12 + row]
            val expected = (0 until 3).sumOf { look.colourMatrix[row][it] * rgb[it] } + look.colourMatrix[row][3]
            assertEquals(expected, media3, 1e-5)
        }
        assertEquals(1f, matrix[15])
        assertEquals(0f, matrix[3])
        assertTrue(filmVideoEffects(look).isNotEmpty())
        assertTrue(filmVideoEffects(FilmStyle.CINEMATIC.look).size <= 1)
    }
}
