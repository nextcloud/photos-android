/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.upload

/** One chunk of a chunked upload: chunk [number] (from 1) holds [length] bytes from [offset]. */
data class Chunk(val number: Int, val offset: Long, val length: Long) {
    val end: Long get() = offset + length
}

/**
 * Splits a file into the chunks of Nextcloud's chunked upload v2 (SPEC §7.17; numbered from 1, every chunk except the
 * last at least 5 MB, at most 10 000 chunks) and works out what is left after an interruption.
 */
object ChunkPlan {
    /** Files above this size are uploaded in chunks (as iOS §7.17). */
    const val CHUNKED_ABOVE: Long = 10L * MIB

    /** Size of a chunk. Small enough that a lost connection costs little, and that SSO can buffer one chunk. */
    const val CHUNK_SIZE: Long = 10L * MIB

    /** The server's limits for chunk numbers and sizes. */
    const val MAX_CHUNKS = 10_000
    const val MIN_CHUNK_SIZE: Long = 5L * MIB

    fun isChunked(size: Long): Boolean = size > CHUNKED_ABOVE

    /**
     * Chunk size for a file of [size] bytes: [preferred], or larger when the file would need more than [MAX_CHUNKS].
     */
    fun chunkSize(size: Long, preferred: Long = CHUNK_SIZE): Long {
        val atLeast = (size + MAX_CHUNKS - 1) / MAX_CHUNKS
        return maxOf(preferred, atLeast, MIN_CHUNK_SIZE)
    }

    /** All chunks of a file of [size] bytes. */
    fun chunks(size: Long, chunkSize: Long = chunkSize(size)): List<Chunk> {
        require(size > 0) { "Empty files are not chunked" }
        require(chunkSize > 0) { "Chunk size must be positive" }
        val count = ((size + chunkSize - 1) / chunkSize).toInt()
        return (0 until count).map { index ->
            val offset = index * chunkSize
            Chunk(number = index + 1, offset = offset, length = minOf(chunkSize, size - offset))
        }
    }

    /**
     * The chunks still to upload when the server has [uploaded] (chunk number to size): a chunk counts only when the
     * server has it whole; a shorter one (cut off mid-upload) is sent again and replaces it.
     */
    fun remaining(size: Long, chunkSize: Long, uploaded: Map<Int, Long>): List<Chunk> =
        chunks(size, chunkSize).filter { uploaded[it.number] != it.length }

    /** Bytes the server already has whole, for the progress bar after a resume. */
    fun uploadedBytes(size: Long, chunkSize: Long, uploaded: Map<Int, Long>): Long =
        chunks(size, chunkSize).filter { uploaded[it.number] == it.length }.sumOf { it.length }
}

private const val MIB = 1024L * 1024L
