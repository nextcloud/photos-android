/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.links

import com.nextcloud.photos.core.domain.sharing.PublicAlbumLink
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** `nc-photos://` links (SPEC §4.6, as photos-apple `DeepLinkTests`). */
class DeepLinksTest {
    private val alice = account("a", "https://cloud.example.com", "alice")
    private val bob = account("b", "https://cloud.example.com/nextcloud", "bob")
    private val carol = account("c", "http://localhost:8089", "carol")
    private val accounts = listOf(alice, bob, carol)

    private fun account(id: String, server: String, user: String) =
        Account(AccountId(id), AccountKind.OWN, server, user, user, user)

    private fun open(url: String) = DeepLinks.resolve(url, accounts, alice.id)

    @Test
    fun routesWithoutAccountOpenInTheAccountShown() {
        assertEquals(IncomingLink.Open(DeepLink.Photo(42)), open("nc-photos://photo/42"))
        assertEquals(IncomingLink.Open(DeepLink.Album("Trip")), open("nc-photos://album/Trip"))
        assertEquals(IncomingLink.Open(DeepLink.Album("Trip", shared = true)), open("nc-photos://album/shared/Trip"))
        assertEquals(IncomingLink.Open(DeepLink.Album("shared")), open("nc-photos://album/shared"))
        assertEquals(IncomingLink.Open(DeepLink.Person("7")), open("nc-photos://person/7"))
        assertEquals(IncomingLink.Open(DeepLink.Place("Lisbon")), open("nc-photos://place/Lisbon"))
        assertEquals(IncomingLink.Open(DeepLink.Memory("years-3")), open("nc-photos://memory/years-3"))
        assertEquals(
            IncomingLink.Open(DeepLink.OnThisDay(LocalDate.of(2026, 12, 8))),
            open("nc-photos://onthisday/2026-12-08"),
        )
        assertEquals(IncomingLink.Open(DeepLink.OnThisDay()), open("nc-photos://onthisday"))
        assertEquals(IncomingLink.Open(DeepLink.Search("red car")), open("nc-photos://search?q=red%20car"))
        assertEquals(IncomingLink.Open(DeepLink.Library), open("nc-photos://"))
        assertEquals(IncomingLink.Open(DeepLink.Photo(42)), open("NC-PHOTOS://Photo/42"))
    }

    @Test
    fun publicAlbumLinksOpenWithoutAnAccount() {
        assertEquals(
            IncomingLink.PublicAlbum(PublicAlbumLink("https://other.example.org", "Ab12")),
            open("https://other.example.org/index.php/apps/photos/public/Ab12"),
        )
        // Also on the server of an account: a public album is not the account's.
        assertEquals(
            IncomingLink.PublicAlbum(PublicAlbumLink("https://cloud.example.com", "Ab12")),
            open("https://cloud.example.com/apps/photos/public/Ab12"),
        )
        assertNull(open("https://cloud.example.com/apps/photos/albums/Lisbon"))
    }

    @Test
    fun invalidLinksAreRefused() {
        assertNull(open("nc-photos://photo/abc"))
        assertNull(open("nc-photos://photo/0"))
        assertNull(open("nc-photos://photo/1/2"))
        assertNull(open("nc-photos://album"))
        assertNull(open("nc-photos://onthisday/yesterday"))
        assertNull(open("nc-photos://unknown/1"))
        assertNull(open("https://cloud.example.com/photo/1"))
    }

    @Test
    fun namesKeepSlashesAndUnicode() {
        val link = DeepLink.Album("Sommer 2025 / Côte d'Azur ☀", shared = true)
        val url = DeepLinks.url(link)
        assertEquals("nc-photos://album/shared/Sommer%202025%20%2F%20C%C3%B4te%20d%27Azur%20%E2%98%80", url)
        assertEquals(IncomingLink.Open(link), open(url))
    }

    @Test
    fun linksForAnAccountNameItsUserAndServer() {
        assertEquals("nc-photos://alice@cloud.example.com/photo/42", DeepLinks.url(DeepLink.Photo(42), alice))
        assertEquals(
            "nc-photos://bob@cloud.example.com/nextcloud/memory/years-1",
            DeepLinks.url(DeepLink.Memory("years-1"), bob),
        )
        assertEquals("nc-photos://carol@localhost:8089/search?q=a%26b", DeepLinks.url(DeepLink.Search("a&b"), carol))
        for (account in accounts) {
            val link = DeepLink.Album("Trip")
            val expected = if (account ==
                alice
            ) {
                IncomingLink.Open(link)
            } else {
                IncomingLink.SwitchAccount(account.id, link)
            }
            assertEquals(expected, open(DeepLinks.url(link, account)))
        }
    }

    @Test
    fun theServerPathDecidesBetweenAccountsOnOneHost() {
        val root = account("r", "https://cloud.example.com", "bob")
        val resolved = DeepLinks.resolve(
            "nc-photos://bob@cloud.example.com/nextcloud/photo/1",
            listOf(root, bob),
            current = null,
        )
        assertEquals(IncomingLink.SwitchAccount(bob.id, DeepLink.Photo(1)), resolved)
        assertEquals(
            IncomingLink.SwitchAccount(root.id, DeepLink.Photo(1)),
            DeepLinks.resolve("nc-photos://bob@cloud.example.com/photo/1", listOf(root, bob), current = null),
        )
    }

    @Test
    fun anAccountThatIsNotLoggedInIsNamed() {
        assertEquals(
            IncomingLink.UnknownAccount("dave@cloud.example.com"),
            open("nc-photos://dave@cloud.example.com/photo/1"),
        )
        assertEquals(IncomingLink.Open(DeepLink.Library), open("nc-photos://alice@cloud.example.com"))
    }
}
