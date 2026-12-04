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
import org.junit.Test

/** The fixtures are a 228-byte JPEG with an XMP segment and a 1793-byte MP4 appended (2.5 s). */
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
    }
}
