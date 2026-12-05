/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.upload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkPlanTest {
    @Test
    fun onlyFilesAboveTenMegabytesAreChunked() {
        assertFalse(ChunkPlan.isChunked(ChunkPlan.CHUNKED_ABOVE))
        assertTrue(ChunkPlan.isChunked(ChunkPlan.CHUNKED_ABOVE + 1))
    }

    @Test
    fun splitsIntoNumberedChunksWithAShorterLastOne() {
        val chunks = ChunkPlan.chunks(size = 25, chunkSize = 10)

        assertEquals(listOf(Chunk(1, 0, 10), Chunk(2, 10, 10), Chunk(3, 20, 5)), chunks)
        assertEquals(25L, chunks.last().end)
    }

    @Test
    fun exactMultipleHasNoEmptyChunk() {
        assertEquals(listOf(Chunk(1, 0, 10), Chunk(2, 10, 10)), ChunkPlan.chunks(size = 20, chunkSize = 10))
    }

    @Test
    fun hugeFilesGetLargerChunksToStayWithinTenThousand() {
        val size = 200L * 1024 * 1024 * 1024 // 200 GiB
        val chunkSize = ChunkPlan.chunkSize(size)

        assertTrue(chunkSize > ChunkPlan.CHUNK_SIZE)
        assertTrue(ChunkPlan.chunks(size, chunkSize).size <= ChunkPlan.MAX_CHUNKS)
        assertEquals(ChunkPlan.CHUNK_SIZE, ChunkPlan.chunkSize(ChunkPlan.CHUNK_SIZE * 3))
    }

    @Test
    fun resumeSkipsWholeChunksAndRepeatsCutOffOnes() {
        val uploaded = mapOf(1 to 10L, 2 to 4L, 4 to 10L)

        val remaining = ChunkPlan.remaining(size = 45, chunkSize = 10, uploaded = uploaded)

        assertEquals(listOf(2, 3, 5), remaining.map { it.number })
        assertEquals(20L, ChunkPlan.uploadedBytes(size = 45, chunkSize = 10, uploaded = uploaded))
    }

    @Test
    fun nothingLeftWhenTheServerHasAllChunks() {
        val uploaded = mapOf(1 to 10L, 2 to 5L)

        assertTrue(ChunkPlan.remaining(size = 15, chunkSize = 10, uploaded = uploaded).isEmpty())
    }

    @Test
    fun chunksOfAnotherSizeAreAllUploadedAgain() {
        // A plan made with another chunk size: none of the server's chunks fits, so all are sent again.
        val uploaded = mapOf(1 to 8L, 2 to 8L)

        assertEquals(2, ChunkPlan.remaining(size = 15, chunkSize = 10, uploaded = uploaded).size)
    }
}
