/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.media

import com.nextcloud.photos.core.domain.media.MotionPhotos
import com.nextcloud.photos.core.domain.media.VideoDuration
import com.nextcloud.photos.core.model.MotionVideo
import com.nextcloud.photos.core.network.NetworkException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class HttpByteSourceTest {
    private val ranges = mutableListOf<String?>()

    /** A server answering range requests for [file] with 206, or with the whole file when [ignoreRanges]. */
    private fun client(file: ByteArray, ignoreRanges: Boolean = false, status: Int? = null) = OkHttpClient.Builder()
        .addInterceptor(
            Interceptor { chain ->
                val range = chain.request().header("Range")
                ranges += range
                val (first, last) = range!!.removePrefix("bytes=").split('-').map { it.toInt() }
                val code = status ?: if (ignoreRanges) HTTP_OK else HTTP_PARTIAL
                val body = if (code == HTTP_PARTIAL) file.copyOfRange(first, last + 1) else file
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("")
                    .body(body.toResponseBody())
                    .build()
            },
        )
        .build()

    private fun resource(name: String) = requireNotNull(javaClass.getResourceAsStream("/media/$name")).readBytes()

    @Test
    fun readsAcrossBlocksWithOneRequestPerBlock() = runTest {
        val file = ByteArray(1000) { it.toByte() }
        val source = HttpByteSource(client(file), URL, file.size.toLong(), blockSize = 100)
        assertArrayEquals(file.copyOfRange(150, 420), source.read(150, 270))
        assertEquals(listOf("bytes=100-199", "bytes=200-299", "bytes=300-399", "bytes=400-499"), ranges)
        // Cached blocks are not requested again; reads past the end are short.
        assertArrayEquals(file.copyOfRange(410, 420), source.read(410, 10))
        assertArrayEquals(file.copyOfRange(990, 1000), source.read(990, 50))
        assertEquals(0, source.read(1000, 10).size)
        assertEquals(5, source.requests)
    }

    @Test
    fun videoDurationWithTwoRequests() = runTest {
        val file = resource("video_moov_end.mp4")
        // Small blocks so that the movie header at the end is its own block, as in a real video.
        val source = HttpByteSource(client(file), URL, file.size.toLong(), blockSize = 256)
        assertEquals(2_500L, VideoDuration.read(source))
        assertEquals(listOf("bytes=0-255", "bytes=768-1023"), ranges.take(2))
    }

    @Test
    fun motionPhotoReadsHeaderAndVideoStart() = runTest {
        val file = resource("motion_photo.jpg")
        val source = HttpByteSource(client(file), URL, file.size.toLong(), blockSize = 1024)
        assertEquals(MotionVideo(file.size - 1793L, 1793L), MotionPhotos.find(source))
        assertEquals(2, source.requests)
    }

    @Test
    fun aServerWithoutRangesStillGivesTheStart() = runTest {
        val file = ByteArray(1000) { it.toByte() }
        val source = HttpByteSource(client(file, ignoreRanges = true), URL, file.size.toLong(), blockSize = 100)
        assertArrayEquals(file.copyOfRange(0, 10), source.read(0, 10))
        assertThrows(java.io.IOException::class.java) { runBlocking { source.read(500, 10) } }
    }

    @Test
    fun errorsAreNetworkExceptions() {
        val source = HttpByteSource(client(ByteArray(10), status = 404), URL, 10)
        val error = assertThrows(NetworkException::class.java) { runBlocking { source.read(0, 4) } }
        assertEquals(404, error.httpStatus)
    }

    private companion object {
        const val URL = "https://cloud.example.com/remote.php/dav/files/alice/Photos/a.jpg"
        const val HTTP_OK = 200
        const val HTTP_PARTIAL = 206
    }
}
