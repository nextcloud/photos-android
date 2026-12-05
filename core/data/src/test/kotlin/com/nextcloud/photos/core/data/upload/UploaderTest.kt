/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.upload

import com.nextcloud.photos.core.database.uploads.UploadEntity
import com.nextcloud.photos.core.domain.upload.ChunkPlan
import com.nextcloud.photos.core.model.UploadError
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeUploadService
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UploaderTest {
    private val server = FakeUploadService()
    private val sources = FakeUploadSources()
    private var ids = 0
    private val uploader = Uploader(server) { "upload-${++ids}" }
    private val credentials = ClientCredentials.Basic("https://cloud.example.com", "alice", "alice", "pw")
    private val saved = mutableListOf<UploadEntity>()
    private var bytes = 0L

    private fun item(uri: String, size: Long) = UploadEntity(
        id = 1,
        accountId = "1",
        sourceUri = uri,
        staged = false,
        name = uri.substringAfterLast('/'),
        mimeType = "image/jpeg",
        size = size,
        modifiedAt = FakeUploadSources.MODIFIED,
        folder = "/Photos",
        state = "RUNNING",
        createdAt = 0,
    )

    private suspend fun upload(item: UploadEntity) = uploader.upload(
        item,
        credentials,
        sources.content(item.sourceUri, item.size),
        save = { saved += it },
        onBytes = { bytes = it },
    )

    @Test
    fun smallFileGoesInOneRequestWithTheCaptureTime() = runTest {
        val data = sources.add("content://picker/IMG_1.jpg", SMALL)

        val outcome = upload(item("content://picker/IMG_1.jpg", SMALL.toLong()))

        assertEquals(UploadOutcome.Done("/Photos/IMG_1.jpg", 100), (outcome as UploadOutcome.Done).copy(etag = null))
        assertArrayEquals(data, server.files["/Photos/IMG_1.jpg"])
        assertEquals(FakeUploadSources.MODIFIED, server.modifiedTimes["/Photos/IMG_1.jpg"])
        assertEquals(listOf("PUT /Photos/IMG_1.jpg"), server.calls)
    }

    @Test
    fun takenNamesGetANumberAndNothingIsOverwritten() = runTest {
        sources.add("content://picker/IMG_1.jpg", SMALL)
        server.files["/Photos/IMG_1.jpg"] = byteArrayOf(1)
        server.files["/Photos/IMG_1 (2).jpg"] = byteArrayOf(2)

        val outcome = upload(item("content://picker/IMG_1.jpg", SMALL.toLong()))

        assertEquals("/Photos/IMG_1 (3).jpg", (outcome as UploadOutcome.Done).remotePath)
        assertArrayEquals(byteArrayOf(1), server.files["/Photos/IMG_1.jpg"])
        assertEquals(3, saved.last().attempt)
    }

    @Test
    fun largeFileIsUploadedInChunksIntoACreatedFolder() = runTest {
        val size = (ChunkPlan.CHUNK_SIZE * 2 + 5).toInt()
        val data = sources.add("content://picker/VID_1.mp4", size)

        val outcome = upload(item("content://picker/VID_1.mp4", size.toLong()))

        assertEquals("/Photos/VID_1.mp4", (outcome as UploadOutcome.Done).remotePath)
        assertArrayEquals(data, server.files["/Photos/VID_1.mp4"])
        assertEquals(
            listOf("MKCOL /Photos", "START upload-1", "CHUNK 1", "CHUNK 2", "CHUNK 3", "MOVE /Photos/VID_1.mp4"),
            server.calls,
        )
        assertEquals("upload-1", saved.first().chunkUploadId)
        assertEquals(size.toLong(), bytes)
    }

    @Test
    fun interruptedChunkedUploadResumesWithTheMissingChunks() = runTest {
        val size = (ChunkPlan.CHUNK_SIZE * 3).toInt()
        val data = sources.add("content://picker/VID_2.mp4", size)
        server.failChunk = 2
        val first = item("content://picker/VID_2.mp4", size.toLong())

        val interrupted = upload(first)
        assertTrue(interrupted is UploadOutcome.Retry)

        server.calls.clear()
        val resumed = upload(saved.last())

        assertEquals("/Photos/VID_2.mp4", (resumed as UploadOutcome.Done).remotePath)
        assertArrayEquals(data, server.files["/Photos/VID_2.mp4"])
        // Chunk 1 stays on the server; the cut-off chunk 2 is sent again.
        assertEquals(listOf("LIST upload-1", "CHUNK 2", "CHUNK 3", "MOVE /Photos/VID_2.mp4"), server.calls)
    }

    @Test
    fun expiredChunkedUploadStartsAgain() = runTest {
        val size = (ChunkPlan.CHUNK_SIZE + 1).toInt()
        sources.add("content://picker/VID_3.mp4", size)
        val expired = item("content://picker/VID_3.mp4", size.toLong())
            .copy(chunkUploadId = "gone", chunkSize = ChunkPlan.CHUNK_SIZE)

        val outcome = upload(expired)

        assertTrue(outcome is UploadOutcome.Done)
        assertEquals(listOf("LIST gone", "MKCOL /Photos", "START upload-1"), server.calls.take(3))
    }

    @Test
    fun chunkedUploadOntoATakenNameIsAssembledUnderTheNextName() = runTest {
        val size = (ChunkPlan.CHUNK_SIZE + 1).toInt()
        sources.add("content://picker/VID_4.mp4", size)
        server.folders += "/Photos"
        server.files["/Photos/VID_4.mp4"] = byteArrayOf(1)

        val outcome = upload(item("content://picker/VID_4.mp4", size.toLong()))

        assertEquals("/Photos/VID_4 (2).mp4", (outcome as UploadOutcome.Done).remotePath)
        assertEquals(2, server.calls.count { it.startsWith("CHUNK") })
    }

    @Test
    fun failuresAreSortedIntoRetryAndFailed() {
        fun status(code: Int) = NetworkException(NetworkFailure.OTHER, httpStatus = code)

        assertTrue(Uploader.classify(NetworkException(NetworkFailure.UNREACHABLE)) is UploadOutcome.Retry)
        assertTrue(Uploader.classify(status(503)) is UploadOutcome.Retry)
        assertTrue(Uploader.classify(status(423)) is UploadOutcome.Retry)
        assertEquals(UploadOutcome.Failed(UploadError.QUOTA), Uploader.classify(status(507)))
        assertEquals(UploadOutcome.Failed(UploadError.REJECTED), Uploader.classify(status(403)))
        assertEquals(UploadOutcome.Failed(UploadError.UNAUTHORIZED), Uploader.classify(status(401)))
        assertEquals(
            UploadOutcome.Failed(UploadError.SOURCE_UNREADABLE),
            Uploader.classify(SourceUnreadableException("gone")),
        )
    }

    private companion object {
        const val SMALL = 1000
    }
}
