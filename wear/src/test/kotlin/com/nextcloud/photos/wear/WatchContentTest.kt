/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wear

import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import com.nextcloud.photos.core.model.WatchDigest
import com.nextcloud.photos.wear.tile.PhotoTileLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.ZoneOffset

/** What the tile shows (SPEC §10): the photo of the day with "n years ago", else why there is none. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS")
class WatchContentTest {
    private val resources: Resources = ApplicationProvider.getApplicationContext<android.content.Context>().resources
    private val today = TestPhotos.today

    private fun content(digest: WatchDigest?, day: java.time.LocalDate = today) =
        WatchContent.of(digest, day, ZoneOffset.UTC, resources)

    @Test
    fun photoOfTheDayOfThisDayInEarlierYears() {
        val content = content(TestPhotos.digest) as WatchContent.Photo
        assertEquals(1L, content.photo.id)
        assertEquals("3 years ago", content.title)
        assertEquals("Lisbon", content.place)
    }

    @Test
    fun theNextDayAFavouriteUntilThePhoneSendsAgain() {
        val content = content(TestPhotos.digest, today.plusDays(1)) as WatchContent.Photo
        assertEquals(WatchDigest.Section.FAVORITES, content.photo.section)
        assertEquals("Photo of the day", content.title)
    }

    @Test
    fun lockedSignedOutAndNothingYet() {
        assertEquals(WatchContent.Locked, content(WatchDigest(today.toEpochDay(), locked = true)))
        assertEquals(WatchContent.OpenPhone(true), content(WatchDigest(today.toEpochDay(), signedOut = true)))
        assertEquals(WatchContent.OpenPhone(false), content(null))
        assertEquals(WatchContent.Empty, content(WatchDigest(today.toEpochDay())))
    }

    @Test
    fun everyContentHasATileLayout() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        listOf(content(TestPhotos.digest), WatchContent.Locked, WatchContent.Empty, WatchContent.OpenPhone(true))
            .forEach { content ->
                val box = PhotoTileLayout.layout(context, content) as LayoutElementBuilders.Box
                assertEquals(1, box.contents.size)
                assertTrue(box.modifiers?.clickable?.onClick is ActionBuilders.LaunchAction)
            }
    }
}
