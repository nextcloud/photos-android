/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.albums.PublicAlbumRepository
import com.nextcloud.photos.core.domain.sharing.PublicAlbumLink
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.PublicAlbum
import com.nextcloud.photos.core.model.PublicPhoto
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/** A public album (SH-6): loading, the album, or why the link does not open; and "Save to device". */
data class PublicAlbumUiState(
    val link: PublicAlbumLink,
    val loading: Boolean = true,
    val album: PublicAlbum? = null,
    val failure: Failure? = null,
    /** A photo being saved to the device. */
    val saving: Long? = null,
    val message: Message? = null,
) {
    enum class Failure {
        /** The link is wrong or was removed (HTTP 404). */
        NOT_FOUND,

        /** No connection to the server. */
        UNREACHABLE,

        /** The server's certificate is not trusted (and the user did not trust it). */
        UNTRUSTED,

        OTHER,
    }

    enum class Message { SAVED, SAVE_FAILED }
}

@HiltViewModel(assistedFactory = PublicAlbumViewModel.Factory::class)
class PublicAlbumViewModel @AssistedInject constructor(
    @Assisted(SERVER) serverUrl: String,
    @Assisted(TOKEN) token: String,
    private val repository: PublicAlbumRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(PublicAlbumUiState(PublicAlbumLink(serverUrl, token)))
    val state: StateFlow<PublicAlbumUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loading = true, failure = null) }
        viewModelScope.launch {
            val result = try {
                Result.success(repository.album(_state.value.link))
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetworkException) {
                Result.failure(e)
            }
            _state.update { state ->
                result.fold(
                    onSuccess = { state.copy(loading = false, album = it, failure = null) },
                    onFailure = { error ->
                        PhotosLog.w(TAG, "Public album not loaded", error)
                        state.copy(loading = false, failure = failure(error as NetworkException))
                    },
                )
            }
        }
    }

    fun save(photo: PublicPhoto) {
        if (_state.value.saving != null) return
        _state.update { it.copy(saving = photo.fileId) }
        viewModelScope.launch {
            val saved = try {
                repository.save(_state.value.link, photo)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetworkException) {
                PhotosLog.w(TAG, "Saving failed", e)
                false
            } catch (e: IOException) {
                PhotosLog.w(TAG, "Saving failed", e)
                false
            }
            val message = if (saved) PublicAlbumUiState.Message.SAVED else PublicAlbumUiState.Message.SAVE_FAILED
            _state.update { it.copy(saving = null, message = message) }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun failure(error: NetworkException) = when {
        // An unknown token: 404, or 401 where the server tries it as a login.
        error.httpStatus == HTTP_NOT_FOUND || error.failure == NetworkFailure.UNAUTHORIZED ->
            PublicAlbumUiState.Failure.NOT_FOUND

        error.failure == NetworkFailure.UNREACHABLE -> PublicAlbumUiState.Failure.UNREACHABLE

        error.failure == NetworkFailure.UNTRUSTED_CERTIFICATE -> PublicAlbumUiState.Failure.UNTRUSTED

        else -> PublicAlbumUiState.Failure.OTHER
    }

    @AssistedFactory
    interface Factory {
        fun create(@Assisted(SERVER) serverUrl: String, @Assisted(TOKEN) token: String): PublicAlbumViewModel
    }

    private companion object {
        const val SERVER = "serverUrl"
        const val TOKEN = "token"
        const val TAG = "PublicAlbum"
        const val HTTP_NOT_FOUND = 404
    }
}
