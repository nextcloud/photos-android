/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.WatchDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** What the watch keeps of the phone's digest (SPEC §10). */
@RunWith(AndroidJUnit4::class)
class DigestStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val folder = File(context.filesDir, "watch-digest")

    private fun jpeg(name: String) = "jpeg of $name".byteInputStream()

    @Test
    fun keepsTheDigestAndItsPhotos() {
        val store = DigestStore(context)
        assertNull(store.digest.value)
        store.save(TestPhotos.digest, ::jpeg)
        assertEquals(TestPhotos.digest, store.digest.value)
        TestPhotos.digest.files.forEach { assertTrue(store.has(it)) }
        // Read again from the files, as another process would.
        assertEquals(TestPhotos.digest, DigestStore(context).digest.value)
    }

    @Test
    fun photosThatDidNotArriveAreLeftOutAndOldOnesDeleted() {
        val store = DigestStore(context)
        store.save(TestPhotos.digest, ::jpeg)
        val next = TestPhotos.digest.copy(
            photos = TestPhotos.digest.photos.drop(2) + TestPhotos.photo(9, WatchDigest.Section.FAVORITES, 2020),
        )
        val opened = mutableListOf<String>()
        store.save(next) { name ->
            opened += name
            null
        }
        // Only the new photo was asked for; it did not come, so it is not shown, and the photo of the day is gone.
        assertEquals(listOf(WatchDigest.fileName(9, "e9")), opened)
        assertEquals(listOf(3L, 4L, 5L), store.digest.value?.photos?.map { it.id })
        assertNull(store.digest.value?.photoOfTheDay)
        assertFalse(File(folder, TestPhotos.digest.photos[0].file).exists())
    }

    @Test
    fun namesThatLeadOutOfTheFolderAreNeverWritten() {
        val store = DigestStore(context)
        val evil = TestPhotos.digest.photos[0].copy(file = "../../evil.jpg")
        store.save(WatchDigest(1, photos = listOf(evil)), ::jpeg)
        assertFalse(File(context.filesDir, "evil.jpg").exists())
        assertTrue(store.digest.value!!.photos.isEmpty())
        assertNull(store.file("../../evil.jpg"))
    }

    @Test
    fun clearForgetsEverything() {
        val store = DigestStore(context)
        store.save(TestPhotos.digest, ::jpeg)
        store.clear()
        assertNull(store.digest.value)
        assertFalse(folder.exists())
    }
}
