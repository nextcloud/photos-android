/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.shortcuts

import com.nextcloud.photos.core.domain.links.DeepLink
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumOwner
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.model.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** What goes into the system's search (SPEC §7.23, as photos-apple `SpotlightContentTests`). */
class SystemSearchContentTest {
    private val albums = listOf(
        Album(id = 1, name = "Lisbon", location = "Portugal"),
        Album(id = 2, name = "Family", owner = AlbumOwner("bob", "Bob")),
    )
    private val people = listOf(
        Person(id = 1, name = "Alice", count = 3),
        Person(id = 2, name = "Hidden", count = 9, hidden = true),
        Person(id = 3, name = "42", count = 5),
        Person(id = 4, name = "Nobody", count = 0),
        Person(id = 5, name = "Bob", count = 7),
    )
    private val places = listOf(Place("Porto", itemCount = 2, countryCode = "PT"), Place("Paris", itemCount = 5))

    private fun entries(lock: Boolean = false) =
        SystemSearchContent.entries(albums, people, places, appLockEnabled = lock, locale = Locale.ENGLISH)

    @Test
    fun albumsOwnAndSharedWithTheirLinks() {
        val found = entries().filter { it.kind == SystemSearchEntry.Kind.ALBUM }
        assertEquals(
            listOf(
                SystemSearchEntry(SystemSearchEntry.Kind.ALBUM, "Lisbon", "Portugal", DeepLink.Album("Lisbon")),
                SystemSearchEntry(SystemSearchEntry.Kind.ALBUM, "Family", null, DeepLink.Album("Family", true)),
            ),
            found,
        )
    }

    @Test
    fun onlyNamedVisiblePeopleWithFacesMostFirst() {
        val found = entries().filter { it.kind == SystemSearchEntry.Kind.PERSON }
        assertEquals(listOf("Bob", "Alice"), found.map { it.title })
        assertEquals(DeepLink.Person("Bob"), found.first().link)
    }

    @Test
    fun placesWithTheirCountryMostPhotosFirst() {
        val found = entries().filter { it.kind == SystemSearchEntry.Kind.PLACE }
        assertEquals(listOf("Paris", "Porto"), found.map { it.title })
        assertEquals(listOf(null, "Portugal"), found.map { it.detail })
        assertEquals(DeepLink.Place("Porto"), found.last().link)
    }

    @Test
    fun nothingWhileAppLockIsOn() {
        assertTrue(entries(lock = true).isEmpty())
    }
}
