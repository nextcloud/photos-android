/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.albums

import com.nextcloud.photos.core.domain.albums.AlbumActivityEvents.Event
import com.nextcloud.photos.core.domain.albums.AlbumActivityEvents.Listed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Activity in shared albums (SH-9, as photos-apple `SharedAlbumActivityTests`). */
class AlbumActivityEventsTest {
    private val trip = Listed("Trip (bob)", "Trip", "Bob", 12, sharedWithMe = true)
    private val family = Listed("Family", "Family", null, 30, sharedWithMe = false, sharedWithPeople = true)
    private val mine = Listed("Mine", "Mine", null, 5, sharedWithMe = false)

    @Test
    fun moreAndNewAlbumsAreActivity() {
        val previous = mapOf("Trip (bob)" to 10, "Family" to 30, "Mine" to 1)
        val events = AlbumActivityEvents.events(
            previous,
            listOf(trip, family.copy(count = 33), mine, Listed("New (anna)", "New", "Anna", 4, sharedWithMe = true)),
            firstListing = false,
        )
        assertEquals(
            listOf(
                Event("Trip (bob)", "Trip", "Bob", 2, newAlbum = false),
                Event("Family", "Family", null, 3, newAlbum = false),
                Event("New (anna)", "New", "Anna", 4, newAlbum = true),
            ),
            events,
        )
    }

    @Test
    fun theFirstListingFewerPhotosAndUnsharedAlbumsAreNot() {
        assertTrue(AlbumActivityEvents.events(emptyMap(), listOf(trip), firstListing = true).isEmpty())
        assertTrue(AlbumActivityEvents.events(mapOf("Trip (bob)" to 20), listOf(trip), false).isEmpty())
        // An own album not shared with people, also a new one: the user made it.
        assertTrue(AlbumActivityEvents.events(emptyMap(), listOf(mine, family), false).isEmpty())
    }
}
