/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.sharing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicAlbumLinksTest {
    @Test
    fun linkWithIndexPhp() {
        assertEquals(
            PublicAlbumLink("https://cloud.example.com", TOKEN),
            PublicAlbumLinks.parse("https://cloud.example.com/index.php/apps/photos/public/$TOKEN"),
        )
    }

    @Test
    fun linkWithoutIndexPhpWithServerPathAndPort() {
        assertEquals(
            PublicAlbumLink("https://example.com:8443/nextcloud", TOKEN),
            PublicAlbumLinks.parse("https://example.com:8443/nextcloud/apps/photos/public/$TOKEN"),
        )
    }

    @Test
    fun trailingPartsQueryAndFragmentAreLeftOut() {
        assertEquals(
            PublicAlbumLink("https://cloud.example.com", TOKEN),
            PublicAlbumLinks.parse("  https://cloud.example.com/index.php/apps/photos/public/$TOKEN/12?x=1#top \n"),
        )
    }

    @Test
    fun httpServerIsUnencrypted() {
        val link = PublicAlbumLinks.parse("http://192.168.1.2/index.php/apps/photos/public/$TOKEN")!!
        assertTrue(link.isUnencrypted)
        assertEquals("192.168.1.2", link.host)
        assertFalse(PublicAlbumLinks.parse("https://cloud.example.com/apps/photos/public/$TOKEN")!!.isUnencrypted)
    }

    @Test
    fun linkIsWrittenBackAsTheWebAppShowsIt() {
        assertEquals(
            "https://example.com/nc/index.php/apps/photos/public/$TOKEN",
            PublicAlbumLinks.parse("https://example.com/nc/apps/photos/public/$TOKEN")!!.url,
        )
    }

    @Test
    fun otherLinksAreNotPublicAlbums() {
        listOf(
            "",
            "cloud.example.com/apps/photos/public/$TOKEN",
            "nc-photos://album/Lisbon",
            "ftp://cloud.example.com/apps/photos/public/$TOKEN",
            "https://cloud.example.com/apps/photos/public/",
            "https://cloud.example.com/apps/photos/albums/Lisbon",
            "https://cloud.example.com/s/$TOKEN",
            "Look: https://cloud.example.com/apps/photos/public/$TOKEN",
        ).forEach { assertNull(it, PublicAlbumLinks.parse(it)) }
    }

    private companion object {
        const val TOKEN = "Ab12Cd34Ef56Gh78Ij90Kl12Mn34Op56"
    }
}
