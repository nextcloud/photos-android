/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.channel

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** The home screen's channel and Watch Next row (SPEC §9): which memories, cover names, links, when to continue. */
@RunWith(AndroidJUnit4::class)
class TvChannelTest {
    private fun memory(id: String) =
        Memory(id, MemoryKind.YearsAgo(1), LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 1), 7, listOf(7), "\"e/7\"")

    @Test
    fun atMostEightMemoriesInTheirOrder() {
        val all = (1..12).map { memory("m$it") }
        assertEquals(all.take(8), TvChannelPlan.memories(all))
    }

    @Test
    fun coverNamesAreSafe() {
        val name = TvChannelPlan.coverName(memory("trip:2025-05/../x"))
        assertEquals("trip202505x-7-e7.jpg", name)
        assertTrue(TvChannelPlan.isValidCoverName(name))
        assertFalse(TvChannelPlan.isValidCoverName("../secret.jpg"))
        assertFalse(TvChannelPlan.isValidCoverName("a/b.jpg"))
    }

    @Test
    fun linksRoundTrip() {
        val link = TvLink.Memory("trip:2025-05-03 Lisbon", play = true)
        assertEquals(link, TvLink.parse(link.uri))
        assertEquals(TvLink.Memory("y1", play = false), TvLink.parse("nc-photos-tv://memories/y1"))
        // The Watch Next row's cards: where a slideshow or video stopped.
        listOf(
            TvLink.Memory("trip:2025-05-03 Lisbon", play = true, from = 42),
            TvLink.Album(7, from = 42),
            TvLink.Album(7),
            TvLink.Video(9, atMillis = 61_000),
        ).forEach { assertEquals(it, TvLink.parse(it.uri)) }
        assertEquals("nc-photos-tv://albums/7/play?from=42", TvLink.Album(7, from = 42).uri)
        assertNull(TvLink.parse("nc-photos-tv://albums/x/play"))
        assertNull(TvLink.parse("nc-photos-tv://albums/7"))
        assertNull(TvLink.parse("nc-photos-tv://videos/x"))
        assertNull(TvLink.parse("nc-photos-tv://memories/y1/play?from=x"))
        assertEquals(TvLink.Video(9, 0), TvLink.parse("nc-photos-tv://videos/9?at=-5"))
        assertNull(TvLink.parse("nc-photos-tv://memories/"))
        assertNull(TvLink.parse("nc-photos-tv://memories/y1/delete"))
        assertNull(TvLink.parse("https://example.com/memories/y1"))
        assertNull(TvLink.parse(null))
    }

    @Test
    fun slideshowsContinueBetweenTheirFirstAndLastPhoto() {
        assertEquals(TvWatchNextPlan.Decision.Ignore, TvWatchNextPlan.slideshow(step = 0, count = 10))
        assertEquals(TvWatchNextPlan.Decision.Continue, TvWatchNextPlan.slideshow(step = 1, count = 10))
        assertEquals(TvWatchNextPlan.Decision.Continue, TvWatchNextPlan.slideshow(step = 8, count = 10))
        assertEquals(TvWatchNextPlan.Decision.Finished, TvWatchNextPlan.slideshow(step = 9, count = 10))
        // Round and round: past the last photo it was seen whole.
        assertEquals(TvWatchNextPlan.Decision.Finished, TvWatchNextPlan.slideshow(step = 13, count = 10))
        assertEquals(TvWatchNextPlan.Decision.Finished, TvWatchNextPlan.slideshow(step = 0, count = 1))
    }

    @Test
    fun videosContinueAfterTenSecondsUntilAlmostTheEnd() {
        val minute = 60_000L
        assertEquals(TvWatchNextPlan.Decision.Ignore, TvWatchNextPlan.video(9_999, minute))
        assertEquals(TvWatchNextPlan.Decision.Continue, TvWatchNextPlan.video(10_000, minute))
        assertEquals(TvWatchNextPlan.Decision.Continue, TvWatchNextPlan.video(56_000, minute))
        assertEquals(TvWatchNextPlan.Decision.Finished, TvWatchNextPlan.video(57_000, minute))
        assertEquals(TvWatchNextPlan.Decision.Finished, TvWatchNextPlan.video(minute, minute))
        // A length not known yet: nothing to show.
        assertEquals(TvWatchNextPlan.Decision.Ignore, TvWatchNextPlan.video(30_000, 0))
    }

    @Test
    fun postersAreSafeAndNotTheChannelsOwn() {
        val name = TvWatchNextPlan.posterName(42, "\"abc/../1\"")
        assertEquals("wn-42-abc1.jpg", name)
        assertTrue(TvChannelPlan.isValidCoverName(name))
    }
}
