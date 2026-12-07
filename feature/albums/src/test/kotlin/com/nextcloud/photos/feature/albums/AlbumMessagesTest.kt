/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.AlbumAddResult
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlbumMessagesTest {
    private val resources = ApplicationProvider.getApplicationContext<android.content.Context>().resources

    @Test
    fun addMessages() {
        assertEquals("3 items added to Trip", addedText(resources, AddedNotice("Trip", AlbumAddResult(3, 0))))
        assertEquals("Already in Trip", addedText(resources, AddedNotice("Trip", AlbumAddResult(0, 0))))
        assertEquals(
            "1 item added to Trip. 2 shared items can't be added: only your own files can be in your albums",
            addedText(resources, AddedNotice("Trip", AlbumAddResult(1, 2))),
        )
        assertEquals(
            "1 shared item can't be added: only your own files can be in your albums",
            addedText(resources, AddedNotice("Trip", AlbumAddResult(0, 1))),
        )
    }
}
