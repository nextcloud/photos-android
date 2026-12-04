/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.media

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.domain.media.ByteSource
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MotionVideo
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class MediaProbesTest {
    private val accounts = FakeAccountRepository()
    private lateinit var databases: LibraryDatabases
    private lateinit var account: Account
    private val opened = mutableListOf<Long>()
    private var offline = false
    private val files = mapOf(VIDEO to "video_moov_end.mp4")

    private val probes by lazy {
        MediaProbes(databases) { _, item: MediaItem ->
            opened += item.fileId
            if (offline) throw IOException("offline")
            bytes(files[item.fileId] ?: "motion_photo.jpg").let(::MemorySource)
        }
    }

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        databases.get(account.id).mediaDao().upsert(
            listOf(
                remotePhoto(VIDEO, path = "/Photos/VID_1.mp4", mimeType = "video/mp4"),
                remotePhoto(MOTION, path = "/Photos/PXL_20250101_120000000.MP.jpg"),
                remotePhoto(SAMSUNG, path = "/Photos/20250101_120000.jpg"),
                remotePhoto(PNG, path = "/Photos/Screenshot.png", mimeType = "image/png"),
            ).map { it.toEntityForTest() },
        )
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private suspend fun timeline() =
        LibraryRepository(databases).timeline(account.id, TimelineFilter.ALL).first().associateBy { it.fileId }

    @Test
    fun theGridGetsDurationsAndMotionPhotosFromTheHeaders() = runTest {
        probes.probe(account, listOf(VIDEO, MOTION, SAMSUNG, PNG))
        // Only videos and photos named like motion photos are read for the grid.
        assertEquals(listOf(VIDEO, MOTION), opened.sorted())
        val entries = timeline()
        assertEquals(2_500L, entries.getValue(VIDEO).durationMs)
        assertTrue(entries.getValue(MOTION).isMotionPhoto)
        assertFalse(entries.getValue(SAMSUNG).isMotionPhoto)
        assertNull(entries.getValue(PNG).durationMs)
    }

    @Test
    fun eachVersionIsReadOnce() = runTest {
        probes.probe(account, listOf(VIDEO))
        probes.probe(account, listOf(VIDEO))
        assertEquals(listOf(VIDEO), opened)
        // A new version (other ETag) is read again, and the old duration no longer shows.
        val dao = databases.get(account.id).mediaDao()
        dao.upsert(listOf(dao.get(VIDEO)!!.copy(etag = "changed")))
        assertNull(timeline().getValue(VIDEO).durationMs)
        probes.probe(account, listOf(VIDEO))
        assertEquals(listOf(VIDEO, VIDEO), opened)
        assertEquals(2_500L, timeline().getValue(VIDEO).durationMs)
    }

    @Test
    fun failuresShowNoBadgeAndAreNotStored() = runTest {
        offline = true
        probes.probe(account, listOf(VIDEO))
        assertNull(timeline().getValue(VIDEO).durationMs)
        assertTrue(databases.get(account.id).mediaProbeDao().probes(listOf(VIDEO)).isEmpty())
    }

    @Test
    fun theViewerFindsMotionPhotosOfAnyName() = runTest {
        val item = LibraryRepository(databases).items(account.id, listOf(SAMSUNG)).single()
        val size = bytes("motion_photo.jpg").size.toLong()
        assertEquals(MotionVideo(size - VIDEO_BYTES, VIDEO_BYTES), probes.motionVideo(account, item))
        // Stored: the grid shows the badge now, and the viewer does not read the file again.
        assertTrue(timeline().getValue(SAMSUNG).isMotionPhoto)
        probes.motionVideo(account, item)
        assertEquals(listOf(SAMSUNG), opened)
        val png = LibraryRepository(databases).items(account.id, listOf(PNG)).single()
        assertNull(probes.motionVideo(account, png))
    }

    @Test
    fun thePlayersDurationIsKeptForVideosWithoutReadableHeader() = runTest {
        val item = LibraryRepository(databases).items(account.id, listOf(VIDEO)).single()
        probes.recordDuration(account, item, 61_000)
        assertEquals(61_000L, timeline().getValue(VIDEO).durationMs)
        // A deleted file's result is dropped (the foreign key), without failing.
        databases.get(account.id).mediaDao().delete(listOf(VIDEO))
        probes.recordDuration(account, item, 1_000)
        assertTrue(databases.get(account.id).mediaProbeDao().probes(listOf(VIDEO)).isEmpty())
    }

    private fun bytes(name: String) = requireNotNull(javaClass.getResourceAsStream("/fixtures/media/$name")).readBytes()

    private class MemorySource(private val bytes: ByteArray) : ByteSource {
        override val size = bytes.size.toLong()

        override suspend fun read(position: Long, length: Int): ByteArray {
            val start = position.toInt().coerceAtMost(bytes.size)
            return bytes.copyOfRange(start, minOf(bytes.size, start + length))
        }
    }

    private companion object {
        const val VIDEO = 1L
        const val MOTION = 2L
        const val SAMSUNG = 3L
        const val PNG = 4L
        const val VIDEO_BYTES = 1793L
    }
}
