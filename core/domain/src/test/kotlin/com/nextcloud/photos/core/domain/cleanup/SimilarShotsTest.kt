/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.cleanup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cases of iOS `SimilarShotsTests`: series of similar shots across the library, for Clean up. */
class SimilarShotsTest {
    private val scene = ShotHash(0L, 0L)

    /** A few bits off: another frame of the same scene. */
    private val alike = ShotHash(0b1011L, 0b110L)

    /** Every bit different: another scene. */
    private val other = ShotHash(-1L, -1L)

    @Suppress("LongParameterList")
    private fun photo(
        id: Long,
        seconds: Long,
        hash: ShotHash,
        name: String? = null,
        folder: String = "/Photos",
        size: Long = 1000,
        quality: Float? = null,
        favorite: Boolean = false,
        canDelete: Boolean = true,
        signals: BestShot.Signals? = null,
    ) = SimilarShots.Photo(
        id = id,
        date = START + seconds,
        hash = hash,
        isFavorite = favorite,
        size = size + id,
        name = name ?: "IMG_$id.jpg",
        directory = folder,
        canDelete = canDelete,
        signals = signals,
        quality = quality,
    )

    @Test
    fun seriesAreCutByLooksAndTime() {
        val photos = listOf(
            photo(1, 0, scene),
            photo(2, 5, alike, quality = 0.9f),
            photo(3, 9, scene),
            // Another scene in between ends the series.
            photo(4, 20, other),
            // Alike, but more than ten minutes later.
            photo(5, 20 + 11 * 60, other),
        )
        val groups = SimilarShots.groups(photos.shuffled())
        assertEquals(1, groups.size)
        val group = groups[0]
        assertEquals(listOf(1L, 2L, 3L), group.ids)
        assertEquals("the best-rated shot", 2L, group.best)
        assertEquals(listOf(2L), group.kept)
        assertEquals(listOf(1L, 3L), group.others)
        assertEquals(1001L + 1003L, group.bytes)
    }

    @Test
    fun newestSeriesFirst() {
        val photos = listOf(photo(1, 0, scene), photo(2, 1, scene), photo(3, 100, other), photo(4, 101, other))
        assertEquals(listOf(listOf(3L, 4L), listOf(1L, 2L)), SimilarShots.groups(photos).map { it.ids })
    }

    /** A HEIC and the JPEG beside it are one shot: never offered against each other, and the kept shot keeps both. */
    @Test
    fun copiesOfOneShotAreOneShot() {
        val heic = photo(1, 0, scene, name = "IMG_0001.HEIC")
        val jpeg = photo(2, 1, scene, name = "IMG_0001.JPG")
        assertTrue("two copies of one shot are no series", SimilarShots.groups(listOf(heic, jpeg)).isEmpty())

        val favorite = photo(3, 4, alike, name = "IMG_0002.JPG", favorite = true)
        val groups = SimilarShots.groups(listOf(heic, jpeg, favorite))
        assertEquals(1, groups.size)
        assertEquals(listOf(listOf(1L, 2L), listOf(3L)), groups[0].shots)
        assertEquals(3L, groups[0].best)
        assertEquals("the other shot goes with all its copies", listOf(1L, 2L), groups[0].others)
    }

    /** The same file in two folders is for Duplicates, not a series of shots. */
    @Test
    fun duplicatesAreNotSeries() {
        val first = SimilarShots.Photo(1, START, scene, size = 5000, name = "IMG_1.jpg", directory = "/Photos")
        val copy = SimilarShots.Photo(2, START, scene, size = 5000, name = "IMG_1.jpg", directory = "/Backup")
        assertTrue(SimilarShots.groups(listOf(first, copy)).isEmpty())
    }

    @Test
    fun favouriteWinsAndOnlyDeletableFilesAreOffered() {
        val photos = listOf(
            photo(1, 0, scene, quality = 0.9f),
            photo(2, 2, scene, favorite = true),
            photo(3, 4, scene, canDelete = false),
            photo(4, 6, scene),
        )
        val group = SimilarShots.groups(photos)[0]
        assertEquals(2L, group.best)
        assertEquals(listOf(1L, 4L), group.others)
        assertEquals(1001L + 1004L, group.bytes)
    }

    @Test
    fun aSeriesWithNothingToDeleteIsLeftOut() {
        val photos = listOf(photo(1, 0, scene, favorite = true), photo(2, 1, scene, canDelete = false))
        assertTrue(SimilarShots.groups(photos).isEmpty())
    }

    /** The builder is fed in time order from a database cursor; a reused builder starts over after `finish`. */
    @Test
    fun builderStartsOverAfterFinishing() {
        val builder = SimilarShots.Builder()
        builder.add(photo(1, 0, scene))
        builder.add(photo(2, 1, scene))
        assertEquals(1, builder.finish().size)
        assertTrue(builder.finish().isEmpty())
    }

    /** Analysed shots are chosen by their signals (sharpest), and the reasons come with the group. */
    @Test
    fun theAnalysedBestShotIsSuggestedWithItsReasons() {
        val photos = listOf(
            photo(1, 0, scene, signals = BestShot.Signals(sharpness = 6f, exposure = 0.9f)),
            photo(2, 1, alike, signals = BestShot.Signals(sharpness = 8.5f, exposure = 0.9f)),
            photo(3, 2, scene),
        )
        val group = SimilarShots.groups(photos).single()
        assertEquals(2L, group.best)
        assertEquals(listOf(BestShot.Reason.SHARPEST), group.reasons)
        assertEquals(2, group.analysed)
        assertEquals(listOf(1L, 3L), group.others)
    }

    private companion object {
        const val START = 1_750_000_000L
    }
}
