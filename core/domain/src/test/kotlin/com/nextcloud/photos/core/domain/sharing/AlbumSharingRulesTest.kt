/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.sharing

import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.model.AlbumCollaborator.Type
import com.nextcloud.photos.core.model.AlbumSharing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumSharingRulesTest {
    private val bob = AlbumCollaborator("bob", "Bob", Type.USER)
    private val anna = AlbumCollaborator("anna", "Anna", Type.USER)
    private val family = AlbumCollaborator("family", "Family", Type.GROUP)
    private val link = AlbumCollaborator("Ab12", "Public link", Type.LINK)

    @Test
    fun addingKeepsWhatSomeoneElseAddedMeanwhile() {
        val merged = AlbumSharingRules.merge(
            base = listOf(bob),
            desired = listOf(bob, family),
            current = listOf(bob, anna),
        )

        assertEquals(listOf(bob, anna, family), merged)
    }

    @Test
    fun removingAppliesToTheServersList() {
        val merged = AlbumSharingRules.merge(
            base = listOf(bob, link),
            desired = listOf(link),
            current = listOf(bob, link, anna),
        )

        assertEquals(listOf(link, anna), merged)
    }

    @Test
    fun aNewLinkIsNotAddedTwice() {
        val merged = AlbumSharingRules.merge(
            base = emptyList(),
            desired = listOf(AlbumCollaborator.newLink()),
            current = listOf(link),
        )

        assertEquals(listOf(link), merged)
    }

    @Test
    fun removingTheLinkMatchesItByType() {
        val merged = AlbumSharingRules.merge(
            base = listOf(AlbumCollaborator("old", "Public link", Type.LINK)),
            desired = emptyList(),
            current = listOf(link),
        )

        assertTrue(merged.isEmpty())
    }

    @Test
    fun aUserAndAGroupWithTheSameIdAreDifferent() {
        val group = AlbumCollaborator("bob", "Bob's group", Type.GROUP)

        assertEquals(listOf(bob, group), AlbumSharingRules.merge(listOf(bob), listOf(bob, group), listOf(bob)))
    }

    @Test
    fun publicUrl() {
        assertEquals(
            "https://cloud.example.com/nc/index.php/apps/photos/public/Ab12",
            AlbumSharingRules.publicAlbumUrl("https://cloud.example.com/nc/", "Ab12"),
        )
        assertTrue(AlbumSharingRules.isUnencrypted("http://192.168.1.2"))
        assertFalse(AlbumSharingRules.isUnencrypted("https://cloud.example.com"))
    }

    @Test
    fun linkToken() {
        assertEquals("Ab12", AlbumSharing(listOf(bob, link)).linkToken)
        assertNull(AlbumSharing(listOf(bob, AlbumCollaborator.newLink())).linkToken)
        assertEquals(listOf(bob), AlbumSharing(listOf(bob, link)).people)
    }

    @Test
    fun availabilityPutsTheOrganizationFirst() {
        assertEquals(
            PublicLinkAvailability.TURNED_OFF_BY_ORGANIZATION,
            AlbumSharingRules.publicLinkAvailability(true, publicLinksEnabled = false, false, false),
        )
        assertEquals(
            PublicLinkAvailability.TURNED_OFF_ON_SERVER,
            AlbumSharingRules.publicLinkAvailability(false, publicLinksEnabled = false, true, false),
        )
        assertEquals(
            PublicLinkAvailability.PROTECTION_REQUIRED,
            AlbumSharingRules.publicLinkAvailability(false, true, passwordEnforced = false, expiryEnforced = true),
        )
        assertEquals(
            PublicLinkAvailability.AVAILABLE,
            AlbumSharingRules.publicLinkAvailability(false, true, false, false),
        )
    }
}
