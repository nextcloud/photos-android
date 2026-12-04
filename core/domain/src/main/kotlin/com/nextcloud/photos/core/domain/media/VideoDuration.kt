/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.media

/**
 * The duration of an MP4 or QuickTime video, read from its movie header (`moov`/`mvhd`) without downloading the video
 * (SPEC §6.4 duration badge; the server has no duration, photos-apple photos-server-api.md). Only the box headers on
 * the way are read: the first block of the file and, when the movie header is at the end (as cameras write it), the
 * block that holds it.
 */
object VideoDuration {
    /** Duration in milliseconds; null for other formats (WebM, MKV, AVI) or a damaged file. */
    suspend fun read(source: ByteSource): Long? {
        var position = 0L
        repeat(MAX_BOXES) {
            val box = if (position + HEADER <= source.size) box(source, position, source.size) else null
            if (box == null || (position == 0L && box.type !in FIRST_BOXES)) return null
            if (box.type == MOOV) return movieHeader(source, box)
            position = box.end
        }
        return null
    }

    private suspend fun movieHeader(source: ByteSource, moov: Box): Long? {
        var position = moov.contentStart
        repeat(MAX_BOXES) {
            if (position + HEADER > moov.end) return null
            val box = box(source, position, moov.end) ?: return null
            if (box.type == MVHD) return duration(source.read(box.contentStart, MVHD_V1_SIZE))
            position = box.end
        }
        return null
    }

    /** mvhd: version, flags, creation and modification time, time scale, duration (32 or 64 bits by version). */
    private fun duration(mvhd: ByteArray): Long? {
        if (mvhd.isEmpty()) return null
        val v1 = mvhd[0].toInt() == 1
        val timescaleAt = if (v1) V1_TIMESCALE else V0_TIMESCALE
        val durationBytes = if (v1) Long.SIZE_BYTES else Int.SIZE_BYTES
        if (mvhd.size < timescaleAt + Int.SIZE_BYTES + durationBytes) return null
        val timescale = mvhd.unsigned(timescaleAt, Int.SIZE_BYTES)
        val duration = mvhd.unsigned(timescaleAt + Int.SIZE_BYTES, durationBytes)
        val unknown = if (v1) duration == -1L else duration == UNKNOWN_V0
        if (timescale == 0L || unknown || duration < 0) return null
        return duration * MILLIS / timescale
    }

    private class Box(val type: String, val contentStart: Long, val end: Long)

    /** The box header at [position]: 32-bit size, type, and a 64-bit size when the first is 1; 0 means "to [limit]". */
    private suspend fun box(source: ByteSource, position: Long, limit: Long): Box? {
        val header = source.read(position, LARGE_HEADER)
        val type = if (header.size >= HEADER) {
            String(header, Int.SIZE_BYTES, Int.SIZE_BYTES, Charsets.ISO_8859_1)
        } else {
            ""
        }
        if (type.isEmpty() || !type.all { it.code in PRINTABLE }) return null
        val small = header.unsigned(0, Int.SIZE_BYTES)
        val headerSize = if (small == 1L) LARGE_HEADER else HEADER
        val size = when (small) {
            0L -> limit - position
            1L -> header.takeIf { it.size >= LARGE_HEADER }?.unsigned(HEADER, Long.SIZE_BYTES) ?: 0
            else -> small
        }
        val valid = size >= headerSize && position + size <= limit
        return if (valid) Box(type, position + headerSize, position + size) else null
    }

    private const val HEADER = 8
    private const val LARGE_HEADER = 16
    private const val MAX_BOXES = 64
    private const val MOOV = "moov"
    private const val MVHD = "mvhd"
    private const val MVHD_V1_SIZE = 32
    private const val V0_TIMESCALE = 12
    private const val V1_TIMESCALE = 20
    private const val UNKNOWN_V0 = 0xFFFFFFFFL
    private const val MILLIS = 1000L
    private val PRINTABLE = 0x20..0x7E

    /** What an ISO base media (ftyp) or QuickTime file starts with. */
    private val FIRST_BOXES = setOf("ftyp", "moov", "mdat", "wide", "free", "skip", "pnot")
}
