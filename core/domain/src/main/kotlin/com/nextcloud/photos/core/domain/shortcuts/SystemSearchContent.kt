/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.shortcuts

import com.nextcloud.photos.core.domain.links.DeepLink
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.model.Place
import com.nextcloud.photos.core.model.Places
import java.util.Locale

/**
 * One album, person or place in the system's search (SPEC §7.23, as iOS `SpotlightEntry`). Its [link] opens it in its
 * account (after asking, when another account is shown).
 *
 * @param detail a second line: the album's location, the place's country
 */
data class SystemSearchEntry(val kind: Kind, val title: String, val detail: String?, val link: DeepLink) {
    enum class Kind { ALBUM, PERSON, PLACE }
}

/**
 * What of an account may go into the system's search (AppSearch, SPEC §7.23, as iOS `SpotlightContent`). Photos
 * themselves are not indexed, only collections. Nothing that is hidden or archived is indexed:
 * - nothing at all while app lock is on (system search shows results outside the app, SPEC §12);
 * - no person hidden on this device, no unnamed person and no person without faces;
 * - a place only while a photo there is in the library and not archived (the index's places, not the server's list);
 * - no thumbnails: a cover can be a photo that was archived since.
 */
object SystemSearchContent {
    fun entries(
        albums: List<Album>,
        people: List<Person>,
        places: List<Place>,
        appLockEnabled: Boolean,
        locale: Locale = Locale.getDefault(),
    ): List<SystemSearchEntry> {
        if (appLockEnabled) return emptyList()
        val albumEntries = albums.map { album ->
            SystemSearchEntry(
                kind = SystemSearchEntry.Kind.ALBUM,
                title = album.name,
                detail = album.location.takeIf(String::isNotBlank),
                link = DeepLink.Album(album.name, shared = album.sharedWithMe),
            )
        }
        val personEntries = people.filter { !it.hidden && !it.unnamed && it.count > 0 && it.name.isNotBlank() }
            .sortedByDescending { it.count }
            .map { SystemSearchEntry(SystemSearchEntry.Kind.PERSON, it.name, null, DeepLink.Person(it.name)) }
        val placeEntries = places.filter { it.name.isNotBlank() && it.itemCount > 0 }
            .sortedByDescending { it.itemCount }
            .map { place ->
                val country = place.countryCode?.takeIf(String::isNotBlank)
                    ?.let { runCatching { Places.countryName(it, locale) }.getOrNull() }
                SystemSearchEntry(SystemSearchEntry.Kind.PLACE, place.name, country, DeepLink.Place(place.name))
            }
        return albumEntries + personEntries + placeEntries
    }
}
