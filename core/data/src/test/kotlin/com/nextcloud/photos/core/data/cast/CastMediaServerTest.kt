/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.cast

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.security.SecureRandom

/** The phone's server for the TV (SPEC §7.2): it answers the TV only, published paths only, and passes ranges on. */
class CastMediaServerTest {
    private val loopback: InetAddress = InetAddress.getLoopbackAddress()
    private val server = CastMediaServer({ loopback }, SecureRandom())
    private val ranges = mutableListOf<String?>()

    private val photo = CastSource { range ->
        ranges += range
        if (range == null) {
            CastResponse(
                200,
                mapOf("Content-Type" to "image/jpeg", "Content-Length" to "5", "Set-Cookie" to "x"),
                body(),
            )
        } else {
            CastResponse(206, mapOf("Content-Type" to "video/mp4", "Content-Range" to "bytes 1-2/5"), body())
        }
    }

    private fun body() = ByteArrayInputStream("hello".toByteArray())

    @After
    fun tearDown() = server.stop()

    private fun get(url: String, method: String = "GET", range: String? = null): HttpURLConnection =
        (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = method
            range?.let { setRequestProperty("Range", it) }
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
        }

    @Test
    fun theTvGetsThePublishedPhoto() {
        val url = server.publish(photo, loopback)!!

        val connection = get(url)

        assertEquals(200, connection.responseCode)
        assertEquals("image/jpeg", connection.contentType)
        assertEquals("hello", connection.inputStream.readBytes().decodeToString())
        // Only what the TV needs passes; nothing of the Nextcloud session.
        assertNull(connection.getHeaderField("Set-Cookie"))
        assertEquals("no-store", connection.getHeaderField("Cache-Control"))
    }

    @Test
    fun videosSeekWithRanges() {
        val url = server.publish(photo, loopback)!!

        val connection = get(url, range = "bytes=1-2")

        assertEquals(206, connection.responseCode)
        assertEquals("bytes 1-2/5", connection.getHeaderField("Content-Range"))
        assertEquals(listOf("bytes=1-2"), ranges)
    }

    @Test
    fun headHasNoBody() {
        val url = server.publish(photo, loopback)!!

        val connection = get(url, method = "HEAD")

        assertEquals(200, connection.responseCode)
        assertEquals(-1, connection.inputStream.read())
    }

    @Test
    fun pathsAreRandomAndOthersAreNotFound() {
        val first = server.publish(photo, loopback)!!
        val second = server.publish(photo, loopback)!!

        assertNotEquals(first, second)
        assertTrue(first.substringAfterLast('/').length >= KEY_LENGTH)
        assertEquals(404, get(first.substringBeforeLast('/') + "/guess").responseCode)
    }

    @Test
    fun onlyTheLastTwoStayPublished() {
        val first = server.publish(photo, loopback)!!
        server.publish(photo, loopback)
        server.publish(photo, loopback)

        assertEquals(404, get(first).responseCode)
    }

    @Test
    fun otherDevicesAreTurnedAway() {
        val tv = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 99))
        val url = server.publish(photo, tv)!!

        // This test connects from the loopback address, not from the TV's.
        assertEquals(403, get(url).responseCode)
        assertTrue(ranges.isEmpty())
    }

    @Test
    fun onlyReading() {
        val url = server.publish(photo, loopback)!!

        assertEquals(405, get(url, method = "DELETE").responseCode)
    }

    @Test
    fun aServerFailureIsABadGateway() {
        val url = server.publish(CastSource { throw IOException("offline") }, loopback)!!

        assertEquals(502, get(url).responseCode)
    }

    @Test(expected = IOException::class)
    fun stoppedItAnswersNoMore() {
        val url = server.publish(photo, loopback)!!
        server.stop()

        get(url).responseCode
    }

    @Test
    fun withoutAnAddressNothingIsPublished() {
        val offline = CastMediaServer({ null }, SecureRandom())

        assertNull(offline.publish(photo, loopback))
    }

    private companion object {
        const val TIMEOUT_MS = 5_000

        /** 16 random bytes in Base64. */
        const val KEY_LENGTH = 22
    }
}
