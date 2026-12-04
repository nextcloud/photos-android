/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.zoom

import com.nextcloud.photos.core.domain.zoom.KeyPhoto.Traits
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The key photo rules of iOS §15.5 that need no aesthetics score. */
class KeyPhotoTest {
    private val plain = KeyPhoto.score(Traits(isFavorite = false))

    @Test
    fun favouriteWins() {
        assertTrue(KeyPhoto.score(Traits(isFavorite = true)) > plain)
        // A favourite video or PNG still beats a plain photo.
        assertTrue(KeyPhoto.score(Traits(isFavorite = true, isVideo = true, isPng = true)) > plain)
    }

    @Test
    fun noPreviewLosesEvenAsFavourite() {
        assertTrue(KeyPhoto.score(Traits(isFavorite = true, hasPreview = false)) < plain)
        assertTrue(
            KeyPhoto.score(Traits(isFavorite = true, hasPreview = false)) <
                KeyPhoto.score(Traits(isFavorite = false, isVideo = true, isPng = true, aspectRatio = 3.0)),
        )
    }

    @Test
    fun videosPngsOddShapesAndMissingBlurHashLose() {
        assertTrue(KeyPhoto.score(Traits(isFavorite = false, isVideo = true)) < plain)
        assertTrue(KeyPhoto.score(Traits(isFavorite = false, isPng = true)) < plain)
        assertTrue(KeyPhoto.score(Traits(isFavorite = false, aspectRatio = 3.0)) < plain)
        assertTrue(KeyPhoto.score(Traits(isFavorite = false, aspectRatio = 0.4)) < plain)
        assertTrue(KeyPhoto.score(Traits(isFavorite = false, hasBlurHash = false)) < plain)
        assertEquals(plain, KeyPhoto.score(Traits(isFavorite = false, aspectRatio = Double.NaN)))
    }

    @Test
    fun traitsFromEntry() {
        val entry = TimelineEntry(
            fileId = 1,
            captureTime = 0,
            kind = MediaKind.VIDEO,
            mimeType = "IMAGE/PNG",
            etag = "e",
            width = 4000,
            height = 1000,
            favorite = true,
            isLivePhoto = false,
            blurHash = null,
            hasPreview = false,
        )
        assertEquals(
            Traits(
                isFavorite = true,
                isVideo = true,
                hasPreview = false,
                aspectRatio = 4.0,
                isPng = true,
                hasBlurHash = false,
            ),
            KeyPhoto.traits(entry),
        )
        assertEquals(1.0, KeyPhoto.traits(entry.copy(width = null)).aspectRatio, 0.0)
    }

    @Test
    fun bestAndHighlights() {
        val scores = floatArrayOf(0f, 2f, 0f, 1.5f, -1f, 1.5f, 0f)
        assertEquals(1, KeyPhoto.best(0..6, scores))
        assertEquals(3, KeyPhoto.best(2..4, scores))
        assertNull(KeyPhoto.best(IntRange.EMPTY, scores))
        assertEquals(listOf(1, 3, 5), KeyPhoto.highlights(0..6, scores, 3))
        assertEquals(listOf(5, 4, 6), KeyPhoto.highlights(4..6, scores, 5))
        assertEquals(emptyList<Int>(), KeyPhoto.highlights(0..6, scores, 0))
        // Ties go to the newest (the first).
        assertEquals(listOf(0, 2), KeyPhoto.highlights(0..2, floatArrayOf(0f, -1f, 0f), 2))
    }
}
