/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wear

import android.content.Context
import android.graphics.drawable.Icon
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PhotoImageComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import com.nextcloud.photos.core.model.WatchDigest
import com.nextcloud.photos.wear.complication.PhotoComplications
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.ZoneOffset

/** The "Photo of the day" complication (SPEC §10, as iOS's accessory families). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS")
class PhotoComplicationsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val photo = Icon.createWithBitmap(TestPhotos.bitmap("1-e1.jpg", 32))
    private val content = WatchContent.of(TestPhotos.digest, TestPhotos.today, ZoneOffset.UTC, context.resources)

    private fun data(type: ComplicationType, content: WatchContent, icon: Icon? = photo) =
        PhotoComplications.data(context, type, content, icon, null)

    @Test
    fun thePhotoWithYearsAgoAndPlace() {
        assertNotNull(data(ComplicationType.PHOTO_IMAGE, content) as PhotoImageComplicationData)
        val small = data(ComplicationType.SMALL_IMAGE, content) as SmallImageComplicationData
        assertEquals(SmallImageType.PHOTO, small.smallImage.type)
        val short = data(ComplicationType.SHORT_TEXT, content) as ShortTextComplicationData
        assertEquals("3 yrs", short.text.getTextAt(context.resources, java.time.Instant.EPOCH))
        assertNotNull(short.smallImage)
        val long = data(ComplicationType.LONG_TEXT, content) as LongTextComplicationData
        assertEquals("3 years ago · Lisbon", long.text.getTextAt(context.resources, java.time.Instant.EPOCH))
    }

    @Test
    fun lockedShowsALockAndNoPhoto() {
        val short = data(ComplicationType.SHORT_TEXT, WatchContent.Locked) as ShortTextComplicationData
        assertEquals("Locked", short.text.getTextAt(context.resources, java.time.Instant.EPOCH))
        assertNull(short.smallImage)
        assertNotNull(short.monochromaticImage)
        val small = data(ComplicationType.SMALL_IMAGE, WatchContent.Locked) as SmallImageComplicationData
        assertEquals(SmallImageType.ICON, small.smallImage.type)
        assertTrue(data(ComplicationType.PHOTO_IMAGE, WatchContent.Locked) is NoDataComplicationData)
    }

    @Test
    fun beforeTheFirstDigestTheLongTextSaysWhatToDo() {
        val long = data(ComplicationType.LONG_TEXT, WatchContent.OpenPhone(signedOut = false), null)
            as LongTextComplicationData
        assertEquals(
            "Open Nextcloud Photos on your phone to see your photos here.",
            long.text.getTextAt(context.resources, java.time.Instant.EPOCH),
        )
    }

    @Test
    fun aFavouriteOfAnotherDaySaysPhotos() {
        val favorite = TestPhotos.digest.copy(photoOfTheDay = 4)
        val other = WatchContent.of(favorite, TestPhotos.today, ZoneOffset.UTC, context.resources)
        val short = data(ComplicationType.SHORT_TEXT, other) as ShortTextComplicationData
        assertEquals("Photos", short.text.getTextAt(context.resources, java.time.Instant.EPOCH))
        assertEquals(WatchDigest.Section.FAVORITES, (other as WatchContent.Photo).photo.section)
    }
}
