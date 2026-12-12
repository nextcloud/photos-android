/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.albums.PublicAlbumRepository
import com.nextcloud.photos.core.data.media.DeviceExport
import com.nextcloud.photos.core.model.PublicAlbum
import com.nextcloud.photos.core.model.PublicPhoto
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.PublicAlbumService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** The public album viewer's logic (SH-6): loading, why a link does not open, trying again, saving. */
@RunWith(AndroidJUnit4::class)
class PublicAlbumViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val server = FakePublicAlbumService()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(): PublicAlbumViewModel {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        return PublicAlbumViewModel(SERVER, TOKEN, PublicAlbumRepository(context, server, DeviceExport(context)))
    }

    @Test
    fun loadsTheAlbum() {
        val state = viewModel().state.value

        assertFalse(state.loading)
        assertEquals("Lisbon", state.album?.title)
        assertEquals(listOf(SERVER to TOKEN), server.reads)
        assertNull(state.failure)
    }

    @Test
    fun unknownOrRemovedLinkIsNotFound() {
        server.failure = NetworkException(NetworkFailure.OTHER, httpStatus = 404)
        assertEquals(PublicAlbumUiState.Failure.NOT_FOUND, viewModel().state.value.failure)

        server.failure = NetworkException(NetworkFailure.UNAUTHORIZED, httpStatus = 401)
        assertEquals(PublicAlbumUiState.Failure.NOT_FOUND, viewModel().state.value.failure)
    }

    @Test
    fun offlineThenTryAgain() {
        server.failure = NetworkException(NetworkFailure.UNREACHABLE)
        val viewModel = viewModel()
        assertEquals(PublicAlbumUiState.Failure.UNREACHABLE, viewModel.state.value.failure)

        server.failure = null
        viewModel.load()

        assertNull(viewModel.state.value.failure)
        assertEquals(1, viewModel.state.value.album?.photos?.size)
    }

    @Test
    fun saveFailureIsReported() {
        server.originalStatus = 500
        val viewModel = viewModel()

        viewModel.save(PHOTO)
        // The download runs on the IO dispatcher.
        val deadline = System.currentTimeMillis() + WAIT_MILLIS
        while (viewModel.state.value.message == null && System.currentTimeMillis() < deadline) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(POLL_MILLIS)
        }

        assertEquals(PublicAlbumUiState.Message.SAVE_FAILED, viewModel.state.value.message)
        assertNull(viewModel.state.value.saving)
        viewModel.messageShown()
        assertNull(viewModel.state.value.message)
    }

    private class FakePublicAlbumService : PublicAlbumService {
        var failure: NetworkException? = null
        var originalStatus = 200
        val reads = mutableListOf<Pair<String, String>>()

        override suspend fun album(serverUrl: String, token: String): PublicAlbum {
            reads += serverUrl to token
            failure?.let { throw it }
            return PublicAlbum("Lisbon", photos = listOf(PHOTO))
        }

        override fun client(serverUrl: String, token: String): OkHttpClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(originalStatus)
                    .message("").body("jpeg".toResponseBody()).build()
            }.build()
    }

    private companion object {
        const val WAIT_MILLIS = 5_000L
        const val POLL_MILLIS = 10L
        const val SERVER = "https://cloud.example.com"
        const val TOKEN = "Ab12Cd34Ef56Gh78Ij90Kl12Mn34Op56"
        val PHOTO = PublicPhoto(1, "1-a.jpg", "a.jpg", "image/jpeg", 1_700_000_000)
    }
}
