/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.channel

import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The home screen's channel (SPEC §9): which memories, cover names and links. */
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
        val link = TvLink("trip:2025-05-03 Lisbon", play = true)
        assertEquals(link, TvLink.parse(link.uri))
        assertEquals(TvLink("y1", play = false), TvLink.parse("nc-photos-tv://memories/y1"))
        assertNull(TvLink.parse("nc-photos-tv://memories/"))
        assertNull(TvLink.parse("nc-photos-tv://memories/y1/delete"))
        assertNull(TvLink.parse("https://example.com/memories/y1"))
        assertNull(TvLink.parse(null))
    }
}
