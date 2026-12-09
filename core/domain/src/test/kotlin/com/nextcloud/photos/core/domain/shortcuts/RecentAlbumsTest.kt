/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.shortcuts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The launcher's recent albums and the assistant's feature names (SPEC §7.23). */
class RecentAlbumsTest {
    private fun album(id: Long, account: String = "a") = RecentAlbum(account, id)

    @Test
    fun anOpenedAlbumMovesToTheFrontAndTheOldestGoes() {
        var recents = emptyList<RecentAlbum>()
        listOf(1L, 2L, 3L).forEach { recents = RecentAlbums.opened(recents, album(it)) }
        assertEquals(listOf(album(3), album(2), album(1)), recents)
        recents = RecentAlbums.opened(recents, album(1))
        assertEquals(listOf(album(1), album(3), album(2)), recents)
        recents = RecentAlbums.opened(recents, album(4))
        assertEquals(listOf(album(4), album(1), album(3)), recents)
    }

    @Test
    fun theSameIdInAnotherAccountIsAnotherAlbum() {
        val recents = RecentAlbums.opened(listOf(album(1, "a")), album(1, "b"))
        assertEquals(listOf(album(1, "b"), album(1, "a")), recents)
        assertEquals(listOf(album(1, "a")), RecentAlbums.withoutAccount(recents, "b"))
    }

    @Test
    fun featuresByTheirNames() {
        val names = mapOf(
            AssistantFeature.SEARCH to listOf("search"),
            AssistantFeature.ON_THIS_DAY to listOf("On this day", "memories"),
            AssistantFeature.BACK_UP to listOf("backup", "back up"),
        )
        assertEquals(AssistantFeature.ON_THIS_DAY, AssistantFeatures.match("  on   THIS day ", names))
        assertEquals(AssistantFeature.BACK_UP, AssistantFeatures.match("Back up", names))
        assertNull(AssistantFeatures.match("Lisbon", names))
        assertNull(AssistantFeatures.match(" ", names))
    }
}
