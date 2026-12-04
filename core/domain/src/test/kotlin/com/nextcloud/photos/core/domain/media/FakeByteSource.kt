/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.media

/**
 * A file in memory that records which bytes were read. [sparse] parts stand for large ranges that are never stored,
 * for example the media data of a long video: reading them fails the test.
 */
class FakeByteSource(private val bytes: ByteArray, private val hole: LongRange? = null, holeSize: Long = 0) :
    ByteSource {
    override val size: Long = bytes.size + holeSize
    val reads = mutableListOf<LongRange>()

    override suspend fun read(position: Long, length: Int): ByteArray {
        val end = minOf(size, position + length)
        if (end <= position) return ByteArray(0)
        reads += position until end
        hole?.let { check(position >= it.last + 1 || end <= it.first) { "read inside the media data at $position" } }
        val holeLength = size - bytes.size
        return ByteArray((end - position).toInt()) { i ->
            val at = position + i
            val index = if (hole != null && at > hole.last) at - holeLength else at
            bytes[index.toInt()]
        }
    }

    companion object {
        fun resource(name: String) = FakeByteSource(
            requireNotNull(FakeByteSource::class.java.getResourceAsStream("/fixtures/media/$name")).readBytes(),
        )
    }
}
