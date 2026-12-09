/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.cast

import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/** Chromecast's logic (SPEC §7.2): what is sent to the TV, when, and that the phone's server goes with the session. */
class TvCastTest {
    private val route = FakeCastRoute()
    private val publisher = FakePublisher()
    private val sources = object : CastSources {
        override suspend fun source(account: Account, item: MediaItem) =
            CastSource { CastResponse(200, emptyMap(), null) }
    }
    private val account = Account(AccountId("cast-test"), AccountKind.OWN, "https://cloud.example.com", "a", "a", "A")

    private fun TestScope.cast(): TvCast {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        return TvCast(route, publisher, sources, backgroundScope, dispatcher).also {
            // Lets the session observer start.
            testScheduler.runCurrent()
        }
    }

    @Test
    fun nothingIsSentWithoutASession() = runTest {
        val cast = cast()
        route.state.value = CastState.Available(listOf(CastDevice("tv", "Living room")))

        assertFalse(cast.show(account, photo(1)))
        assertTrue(route.shown.isEmpty())
        assertTrue(publisher.published.isEmpty())
    }

    @Test
    fun aPhotoGoesAsAJpegPreviewForTheTvOnly() = runTest {
        val cast = cast()
        route.connectSession()

        assertTrue(cast.show(account, photo(1)))

        val media = route.shown.single()
        assertEquals(CastMedia("http://phone/1", "image/jpeg", "IMG_1.HEIC", video = false), media)
        assertEquals(route.address, publisher.published.single().second)
    }

    @Test
    fun theSamePhotoIsSentOnce() = runTest {
        val cast = cast()
        route.connectSession()

        cast.show(account, photo(1))
        // The item changes (a favourite), not the photo.
        assertFalse(cast.show(account, photo(1).copy(favorite = true)))

        assertEquals(1, route.shown.size)
    }

    @Test
    fun pagingFollowsOnTheTv() = runTest {
        val cast = cast()
        route.connectSession()

        cast.show(account, photo(1))
        cast.show(account, photo(2))
        cast.show(account, photo(1))

        assertEquals(listOf("http://phone/1", "http://phone/2", "http://phone/3"), route.shown.map { it.url })
    }

    @Test
    fun anEditedPhotoIsSentAgain() = runTest {
        val cast = cast()
        route.connectSession()

        cast.show(account, photo(1))
        assertTrue(cast.show(account, photo(1).copy(etag = "edited")))
    }

    @Test
    fun videosPlayAsTheFileWithATypeTheReceiverKnows() = runTest {
        val cast = cast()
        route.connectSession()

        cast.show(account, photo(1).copy(kind = MediaKind.VIDEO, mimeType = "video/quicktime", name = "IMG_1.MOV"))
        cast.show(account, photo(2).copy(kind = MediaKind.VIDEO, mimeType = "video/webm", name = "clip.webm"))

        assertEquals(listOf("video/mp4", "video/webm"), route.shown.map { it.mimeType })
        assertTrue(route.shown.all { it.video })
    }

    @Test
    fun anEndedSessionStopsThePhonesServer() = runTest {
        val cast = cast()
        route.connectSession()
        cast.show(account, photo(1))
        testScheduler.runCurrent()
        val stoppedBefore = publisher.stopped

        route.state.value = CastState.Available(listOf(CastDevice("tv", "Living room")))
        testScheduler.runCurrent()

        assertEquals(stoppedBefore + 1, publisher.stopped)
    }

    @Test
    fun aNewSessionShowsThePhotoAgain() = runTest {
        val cast = cast()
        route.connectSession(session = "one")
        cast.show(account, photo(1))

        route.state.value = CastState.NoDevices
        testScheduler.runCurrent()
        route.connectSession(session = "two")

        assertTrue(cast.show(account, photo(1)))
        assertEquals(2, route.shown.size)
    }

    @Test
    fun withoutAnAddressInTheTvsNetworkNothingIsSentAndTheNextTryCan() = runTest {
        val cast = cast()
        route.connectSession()
        publisher.offline = true

        assertFalse(cast.show(account, photo(1)))

        publisher.offline = false
        assertTrue(cast.show(account, photo(1)))
    }

    @Test
    fun withoutCastNothingHappens() = runTest {
        val cast = TvCast(NoCastRoute, publisher, sources, backgroundScope, UnconfinedTestDispatcher(testScheduler))

        assertEquals(CastState.Unsupported, cast.state.value)
        assertFalse(cast.show(account, photo(1)))
        assertTrue(publisher.published.isEmpty())
    }

    private fun photo(id: Long) = MediaItem(
        fileId = id, path = "/Photos/IMG_$id.HEIC", name = "IMG_$id.HEIC", mimeType = "image/heic",
        kind = MediaKind.IMAGE, size = 1, etag = "e$id", modifiedTime = 0, uploadTime = null, captureTime = 0,
        width = 4000, height = 3000, latitude = null, longitude = null, place = null, placeCountry = null,
        favorite = false, permissions = null, mountType = null, ownerId = null, hasPreview = true, blurHash = null,
        livePhotoPeer = null, isLivePhotoVideo = false, caption = null,
    )

    private class FakeCastRoute : CastRoute {
        override val state = MutableStateFlow<CastState>(CastState.NoDevices)
        val shown = mutableListOf<CastMedia>()
        val address: InetAddress = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 20))

        fun connectSession(session: String = "s") {
            state.value = CastState.Connected("Living room", session)
        }

        override fun startDiscovery() = AutoCloseable {}

        override fun connect(deviceId: String) = connectSession()

        override fun disconnect() {
            state.value = CastState.NoDevices
        }

        override fun deviceAddress(): InetAddress = address

        override fun show(media: CastMedia) {
            shown += media
        }
    }

    private class FakePublisher : CastPublisher {
        val published = mutableListOf<Pair<CastSource, InetAddress?>>()
        var stopped = 0
        var offline = false

        override fun publish(source: CastSource, device: InetAddress?): String? {
            if (offline) return null
            published += source to device
            return "http://phone/${published.size}"
        }

        override fun stop() {
            stopped++
        }
    }
}
