/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.media

import com.nextcloud.photos.core.model.MotionVideo
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/**
 * The fixtures are a 228-byte JPEG with an XMP segment and a 1793-byte MP4 appended (2.5 s); HEIC motion photos are
 * made of boxes around the same MP4.
 */
class MotionPhotosTest {
    @Test
    fun motionPhotoWithContainerDirectory() = runTest {
        val source = FakeByteSource.resource("motion_photo.jpg")
        val video = MotionPhotos.find(source)
        assertEquals(MotionVideo(offset = source.size - VIDEO_SIZE, length = VIDEO_SIZE), video)
    }

    @Test
    fun legacyMicroVideo() = runTest {
        val source = FakeByteSource.resource("micro_video.jpg")
        assertEquals(MotionVideo(source.size - VIDEO_SIZE, VIDEO_SIZE), MotionPhotos.find(source))
    }

    @Test
    fun theEmbeddedVideoIsAnMp4WithItsDuration() = runTest {
        val source = FakeByteSource.resource("motion_photo.jpg")
        val video = MotionPhotos.find(source)!!
        val embedded = object : ByteSource {
            override val size = video.length
            override suspend fun read(position: Long, length: Int) =
                source.read(video.offset + position, minOf(length.toLong(), video.length - position).toInt())
        }
        assertEquals(2_500L, VideoDuration.read(embedded))
    }

    @Test
    fun onlyTheHeaderAndTheVideoStartAreRead() = runTest {
        val source = FakeByteSource.resource("motion_photo.jpg")
        MotionPhotos.find(source)
        val videoStart = source.size - VIDEO_SIZE
        // Segment headers and the XMP, then 8 bytes where the video starts.
        assertEquals(listOf(videoStart until videoStart + 8), source.reads.filter { it.first >= videoStart })
    }

    /** A HEIC with its boxes (ftyp, meta, mdat) and the MP4 of the motion photo fixture in an `mpvd` box. */
    private suspend fun heic(video: ByteArray?, boxed: Boolean = true, large: Boolean = false): ByteArray {
        val boxes = box("ftyp", "heic\u0000\u0000\u0000\u0000mif1heic".toByteArray()) +
            box("meta", ByteArray(META)) + box("mdat", ByteArray(MDAT))
        val motion = when {
            video == null -> ByteArray(0)
            !boxed -> video
            large -> largeBox("mpvd", video)
            else -> box("mpvd", video)
        }
        return boxes + motion
    }

    private suspend fun fixtureVideo(): ByteArray {
        val source = FakeByteSource.resource("motion_photo.jpg")
        return source.read(source.size - VIDEO_SIZE, VIDEO_SIZE.toInt())
    }

    private fun box(type: String, payload: ByteArray): ByteArray =
        ByteBuffer.allocate(BOX_HEADER + payload.size).putInt(BOX_HEADER + payload.size)
            .put(type.toByteArray(Charsets.ISO_8859_1)).put(payload).array()

    private fun largeBox(type: String, payload: ByteArray): ByteArray =
        ByteBuffer.allocate(LARGE_HEADER + payload.size).putInt(1).put(type.toByteArray(Charsets.ISO_8859_1))
            .putLong(LARGE_HEADER + payload.size.toLong()).put(payload).array()

    @Test
    fun heicWithTheVideoInAnMpvdBox() = runTest {
        val bytes = heic(fixtureVideo())
        val source = FakeByteSource(bytes)
        val video = MotionPhotos.find(source)
        assertEquals(MotionVideo(bytes.size - VIDEO_SIZE, VIDEO_SIZE), video)
        // Box headers only, then 8 bytes where the video starts.
        assertTrue(source.reads.all { it.last - it.first < LARGE_HEADER })
        val large = heic(fixtureVideo(), large = true)
        assertEquals(MotionVideo(large.size - VIDEO_SIZE, VIDEO_SIZE), MotionPhotos.find(FakeByteSource(large)))
    }

    @Test
    fun heicWithTheVideoAppendedAfterItsBoxes() = runTest {
        val bytes = heic(fixtureVideo(), boxed = false)
        assertEquals(MotionVideo(bytes.size - VIDEO_SIZE, VIDEO_SIZE), MotionPhotos.find(FakeByteSource(bytes)))
    }

    @Test
    fun heicWithoutVideoOrWithSomethingElseInTheBox() = runTest {
        assertNull(MotionPhotos.find(FakeByteSource(heic(null))))
        assertNull(MotionPhotos.find(FakeByteSource(heic(ByteArray(VIDEO_SIZE.toInt())))))
        // A box larger than the file: broken, nothing found.
        val broken = heic(fixtureVideo()).copyOf(META)
        assertNull(MotionPhotos.find(FakeByteSource(broken)))
    }

    @Test
    fun plainPhotosAndVideosAreNotMotionPhotos() = runTest {
        assertNull(MotionPhotos.find(FakeByteSource.resource("still.jpg")))
        assertNull(MotionPhotos.find(FakeByteSource.resource("video_moov_end.mp4")))
        assertNull(MotionPhotos.find(FakeByteSource(ByteArray(0))))
    }

    @Test
    fun anOffsetThatDoesNotPointAtAnMp4IsIgnored() = runTest {
        // An edited photo keeps the XMP but loses the video.
        val original = FakeByteSource.resource("micro_video.jpg")
        val edited = original.read(0, original.size.toInt())
        edited.fill(0, edited.size - VIDEO_SIZE.toInt(), edited.size)
        assertNull(MotionPhotos.find(FakeByteSource(edited)))
    }

    @Test
    fun containerItemsWithPaddingAndMoreItems() {
        val xmp = """
            <x:xmpmeta><rdf:RDF><rdf:Description GCamera:MotionPhoto="1">
            <Container:Directory><rdf:Seq>
            <rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary"
              Item:Length="0" Item:Padding="59"/></rdf:li>
            <rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto"
              Item:Length="5000" Item:Padding="0"/></rdf:li>
            <rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="GainMap"
              Item:Length="700"/></rdf:li>
            </rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>
        """.trimIndent()
        assertEquals(MotionVideo(offset = 10_000 - 700 - 5_000, length = 5_000), MotionPhotos.parse(xmp, 10_000))
    }

    @Test
    fun motionPhotoZeroHasNoVideo() {
        val xmp = """<rdf:Description GCamera:MotionPhoto="0" GCamera:MicroVideoOffset="100"/>"""
        assertNull(MotionPhotos.parse(xmp, 10_000))
    }

    @Test
    fun elementFormAndOffsetsOutsideTheFile() {
        assertEquals(
            MotionVideo(9_900, 100),
            MotionPhotos.parse("<GCamera:MicroVideoOffset>100</GCamera:MicroVideoOffset>", 10_000),
        )
        assertNull(MotionPhotos.parse("<GCamera:MicroVideoOffset>20000</GCamera:MicroVideoOffset>", 10_000))
        assertNull(MotionPhotos.parse("<rdf:Description/>", 10_000))
    }

    private companion object {
        const val VIDEO_SIZE = 1793L
        const val META = 100
        const val MDAT = 400
        const val BOX_HEADER = 8
        const val LARGE_HEADER = 16
    }
}
