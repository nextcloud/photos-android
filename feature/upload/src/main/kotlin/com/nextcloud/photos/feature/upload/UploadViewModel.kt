/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.library.TimelineFolders
import com.nextcloud.photos.core.data.upload.UploadQueue
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.Upload
import com.nextcloud.photos.core.model.UploadSummary
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The folder picker of the upload sheet: the folder shown and its subfolders. */
data class FolderBrowser(
    val path: String,
    val children: List<String> = emptyList(),
    val loading: Boolean = true,
    val failure: NetworkFailure? = null,
)

/**
 * The upload sheet (SPEC §7.17): what was picked or shared, to which account and folder.
 *
 * @param copy shared files are copied into the app before the share ends (their permission ends with it)
 */
data class UploadSheetState(
    val uris: List<String>,
    val photos: Int,
    val videos: Int,
    val accounts: List<Account>,
    val account: Account,
    val folder: String,
    val copy: Boolean,
    val browser: FolderBrowser? = null,
    val adding: Boolean = false,
) {
    val count: Int get() = uris.size
}

data class UploadUiState(
    val sheet: UploadSheetState? = null,
    val uploads: List<Upload> = emptyList(),
    val summary: UploadSummary = UploadSummary(),
)

/** One-off results for the screen (a snackbar, or closing the share screen). */
sealed interface UploadEvent {
    data class Queued(val count: Int) : UploadEvent

    data object NothingReadable : UploadEvent

    /** Shared files, but no account is signed in. */
    data object NoAccount : UploadEvent
}

/** Picking, the upload sheet and the transfers view (SPEC §7.17). */
@HiltViewModel
class UploadViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val queue: UploadQueue,
    private val folders: TimelineFolders,
) : ViewModel() {

    private val sheet = MutableStateFlow<UploadSheetState?>(null)
    private val events = Channel<UploadEvent>(Channel.BUFFERED)
    val event: Flow<UploadEvent> = events.receiveAsFlow()

    val state: StateFlow<UploadUiState> = combine(sheet, queue.uploads) { sheet, uploads ->
        UploadUiState(sheet = sheet, uploads = uploads, summary = UploadSummary.of(uploads))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UploadUiState())

    /**
     * Opens the sheet for [uris] with their MIME types (photo or video). [copy] for shared files. Nothing happens
     * without a signed-in account.
     */
    fun open(uris: List<String>, mimeTypes: List<String?>, copy: Boolean) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val all = accounts.accounts.first()
            val account = accounts.currentAccount.first() ?: all.firstOrNull()
            if (account == null) {
                events.send(UploadEvent.NoAccount)
                return@launch
            }
            val videos = mimeTypes.count { it?.startsWith("video/") == true }
            sheet.value = UploadSheetState(
                uris = uris,
                photos = uris.size - videos,
                videos = videos,
                accounts = all,
                account = account,
                folder = queue.destination(account),
                copy = copy,
            )
        }
    }

    fun dismiss() {
        sheet.value = null
    }

    fun chooseAccount(id: AccountId) {
        val current = sheet.value ?: return
        val account = current.accounts.firstOrNull { it.id == id } ?: return
        viewModelScope.launch {
            val folder = queue.destination(account)
            sheet.update { it?.copy(account = account, folder = folder, browser = null) }
        }
    }

    fun openBrowser() = browse(sheet.value?.folder ?: "/")

    fun closeBrowser() = sheet.update { it?.copy(browser = null) }

    fun browse(path: String) {
        val account = sheet.value?.account ?: return
        sheet.update { it?.copy(browser = FolderBrowser(path)) }
        viewModelScope.launch {
            val result = runCatching { folders.subfolders(account, path) }
            result.exceptionOrNull()?.let {
                if (it is CancellationException) throw it
                PhotosLog.w(TAG, "Listing folders failed", it)
            }
            val failure = result.exceptionOrNull()?.let { (it as? NetworkException)?.failure ?: NetworkFailure.OTHER }
            sheet.update { state ->
                state?.copy(
                    browser = state.browser?.takeIf { it.path == path }
                        ?.copy(children = result.getOrDefault(emptyList()), loading = false, failure = failure),
                )
            }
        }
    }

    fun browseUp() {
        val path = sheet.value?.browser?.path ?: return
        browse(path.substringBeforeLast('/').ifEmpty { "/" })
    }

    /** "Choose" in the folder picker. */
    fun useBrowsed() = sheet.update { state ->
        state?.browser?.let { state.copy(folder = it.path, browser = null) } ?: state
    }

    /** "Upload" in the sheet: adds the files to the queue; the worker takes it from there. */
    fun confirm() {
        val current = sheet.value?.takeIf { !it.adding } ?: return
        sheet.value = current.copy(adding = true)
        viewModelScope.launch {
            val added = queue.enqueue(current.account.id, current.uris, current.folder, current.copy)
            sheet.value = null
            events.send(if (added > 0) UploadEvent.Queued(added) else UploadEvent.NothingReadable)
        }
    }

    fun cancel(id: Long) {
        viewModelScope.launch { queue.cancel(id) }
    }

    fun cancelAll() {
        viewModelScope.launch { queue.cancelAll() }
    }

    fun retry(id: Long) {
        viewModelScope.launch { queue.retry(id) }
    }

    fun retryFailed() {
        viewModelScope.launch { queue.retryFailed() }
    }

    fun clearFinished() {
        viewModelScope.launch { queue.clearFinished() }
    }

    private companion object {
        const val TAG = "Upload"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
