/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.media

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer

class VideoDurationTest {
    @Test
    fun movieHeaderAtTheEnd() = runTest {
        // ffmpeg's default: ftyp, free, mdat, moov
        assertEquals(2_500L, VideoDuration.read(FakeByteSource.resource("video_moov_end.mp4")))
    }

    @Test
    fun quickTimeWithMovieHeaderFirst() = runTest {
        assertEquals(1_500L, VideoDuration.read(FakeByteSource.resource("video_faststart.mov")))
    }

    @Test
    fun skipsTheMediaDataOfALargeVideo() = runTest {
        // 4 GiB of media data (64-bit box size) that is never read, then the movie header.
        val mediaData = 4L * 1024 * 1024 * 1024
        val ftyp = box("ftyp", "isom".toByteArray() + ByteArray(4))
        val mdatHeader = ByteBuffer.allocate(16).putInt(1).put("mdat".toByteArray()).putLong(16 + mediaData).array()
        val moov = box("moov", box("mvhd", mvhdV1(timescale = 90_000, duration = 90_000L * 3_725)))
        val source = FakeByteSource(
            ftyp + mdatHeader + moov,
            hole = (ftyp.size + 16L) until (ftyp.size + 16L + mediaData),
            holeSize = mediaData,
        )
        assertEquals(3_725_000L, VideoDuration.read(source))
        // Box headers of ftyp, mdat, moov and mvhd, then the movie header itself
        assertEquals(5, source.reads.size)
    }

    @Test
    fun otherFormatsHaveNoDuration() = runTest {
        assertNull(VideoDuration.read(FakeByteSource.resource("still.jpg")))
        // WebM (EBML header)
        assertNull(
            VideoDuration.read(FakeByteSource(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(60))),
        )
        assertNull(VideoDuration.read(FakeByteSource(ByteArray(0))))
    }

    @Test
    fun damagedFilesHaveNoDuration() = runTest {
        val ftyp = box("ftyp", "isom".toByteArray() + ByteArray(4))
        // A box larger than the file
        val truncated = ftyp + ByteBuffer.allocate(8).putInt(10_000).put("mdat".toByteArray()).array()
        assertNull(VideoDuration.read(FakeByteSource(truncated)))
        // A movie header with an unknown duration
        val unknown = ftyp + box("moov", box("mvhd", mvhdV0(timescale = 1000, duration = 0xFFFFFFFF.toInt())))
        assertNull(VideoDuration.read(FakeByteSource(unknown)))
        // Time scale 0
        assertNull(VideoDuration.read(FakeByteSource(ftyp + box("moov", box("mvhd", mvhdV0(0, 1000))))))
    }

    @Test
    fun movieHeaderAfterOtherBoxesOfTheMovie() = runTest {
        val ftyp = box("ftyp", "qt  ".toByteArray() + ByteArray(4))
        val moov = box("moov", box("udta", ByteArray(20)) + box("mvhd", mvhdV0(timescale = 600, duration = 600 * 42)))
        assertEquals(42_000L, VideoDuration.read(FakeByteSource(ftyp + moov)))
    }

    private fun box(type: String, content: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + content.size).putInt(8 + content.size).put(type.toByteArray()).put(content).array()

    private fun mvhdV0(timescale: Int, duration: Int): ByteArray =
        ByteBuffer.allocate(100).putInt(0).putInt(0).putInt(0).putInt(timescale).putInt(duration).array()

    private fun mvhdV1(timescale: Int, duration: Long): ByteArray =
        ByteBuffer.allocate(112).putInt(1 shl 24).putLong(0).putLong(0).putInt(timescale).putLong(duration).array()
}
