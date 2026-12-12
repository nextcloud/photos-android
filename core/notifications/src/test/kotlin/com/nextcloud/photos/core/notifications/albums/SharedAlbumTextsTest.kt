/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications.albums

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.AlbumActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** What the shared albums' notification says (SH-9). */
@RunWith(AndroidJUnit4::class)
class SharedAlbumTextsTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val added = AlbumActivity(1, 10, "Lisbon", "Bob", 12, newAlbum = false, detectedAt = 0)
    private val shared = AlbumActivity(2, 11, "Porto", "Anna", 3, newAlbum = true, detectedAt = 0)

    @Test
    fun oneAlbumByNameSeveralCounted() {
        assertEquals("New in shared albums", SharedAlbumTexts.text(resources, listOf(added), false).title)
        assertEquals("12 new photos in “Lisbon”", SharedAlbumTexts.text(resources, listOf(added), false).body)
        assertEquals("Anna shared “Porto” with you", SharedAlbumTexts.text(resources, listOf(shared), false).body)
        assertEquals("Something new in 2 albums", SharedAlbumTexts.text(resources, listOf(added, shared), false).body)
        // App lock: no album names.
        assertEquals("Something new in 1 album", SharedAlbumTexts.text(resources, listOf(added), true).body)
    }
}
