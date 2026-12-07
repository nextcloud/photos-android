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
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.TimelineFolders
import com.nextcloud.photos.core.data.upload.UploadQueue
import com.nextcloud.photos.core.domain.albums.AlbumNameError
import com.nextcloud.photos.core.domain.albums.AlbumSorting
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AlbumSortOrder
import com.nextcloud.photos.core.model.Upload
import com.nextcloud.photos.core.model.UploadSummary
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.nextcloud.photos.core.domain.albums.albumNameError as checkAlbumName

/** The folder picker of the upload sheet: the folder shown and its subfolders. */
data class FolderBrowser(
    val path: String,
    val children: List<String> = emptyList(),
    val loading: Boolean = true,
    val failure: NetworkFailure? = null,
)

/** An album of the sheet's account, to upload into (AL-4). */
data class AlbumChoice(val id: Long, val name: String)

/** The album the files go into once uploaded (AL-4, SPEC §7.17): one of the account's, or a new one. */
sealed interface UploadAlbum {
    val name: String

    data class Existing(val id: Long, override val name: String) : UploadAlbum

    /** Created when the user taps Upload (offline first, through the outbox), so a cancelled sheet leaves nothing. */
    data class New(override val name: String) : UploadAlbum
}

/**
 * The upload sheet (SPEC §7.17): what was picked or shared, to which account, folder and album.
 *
 * @param copy shared files are copied into the app before the share ends (their permission ends with it)
 * @param albums the account's own albums; null where the server has no Photos albums (no album row then)
 * @param album the album the files are added to once uploaded, or none
 * @param choosingAlbum the album chooser is open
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
    val albums: List<AlbumChoice>? = null,
    val album: UploadAlbum? = null,
    val choosingAlbum: Boolean = false,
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

/** Picking, the upload sheet and the transfers view (SPEC §7.17), and drops (SPEC §7.24). */
@Suppress("TooManyFunctions") // the actions of the sheet and the transfers view
@HiltViewModel
class UploadViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val queue: UploadQueue,
    private val folders: TimelineFolders,
    private val albums: AlbumRepository,
    private val features: ServerFeaturesRepository,
) : ViewModel() {

    private val sheet = MutableStateFlow<UploadSheetState?>(null)

    /** Keeps the sheet's album list current while it shows (AL-4). */
    private var albumsJob: Job? = null
    private val events = Channel<UploadEvent>(Channel.BUFFERED)
    val event: Flow<UploadEvent> = events.receiveAsFlow()

    val state: StateFlow<UploadUiState> = combine(sheet, queue.uploads) { sheet, uploads ->
        UploadUiState(sheet = sheet, uploads = uploads, summary = UploadSummary.of(uploads))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UploadUiState())

    /** The account drops go to; this app's own photos of it are told apart from files of other apps (SPEC §7.24). */
    val account: StateFlow<AccountId?> = accounts.currentAccount.map { it?.id }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * Files dropped onto the app (SPEC §6.6, §7.24): uploaded at once to the upload folder (the one chosen last, as the
     * sheet would suggest), into [albumId] when they were dropped onto an album, into [folder] when they were dropped
     * onto a folder (FS-1). They are copied into the app first, because the drop's read permission ends with the
     * window; [onRead] runs once that is done.
     */
    fun uploadDropped(uris: List<String>, albumId: Long? = null, onRead: () -> Unit = {}, folder: String? = null) {
        if (uris.isEmpty()) return onRead()
        viewModelScope.launch {
            val account = accounts.currentAccount.first()
            if (account == null) {
                onRead()
                events.send(UploadEvent.NoAccount)
                return@launch
            }
            val added = try {
                queue.enqueue(account.id, uris, folder ?: queue.destination(account), copy = true, albumId = albumId)
            } finally {
                onRead()
            }
            events.send(if (added > 0) UploadEvent.Queued(added) else UploadEvent.NothingReadable)
        }
    }

    /**
     * Opens the sheet for [uris] with their MIME types (photo or video). [copy] for shared files. [albumId], an album
     * of the current account, is chosen already ("Add from this device" in an album, AL-4), and so is [folder] ("Upload
     * to this folder", FS-1). Nothing happens without a signed-in account.
     */
    fun open(
        uris: List<String>,
        mimeTypes: List<String?>,
        copy: Boolean,
        albumId: Long? = null,
        folder: String? = null,
    ) {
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
                folder = folder ?: queue.destination(account),
                copy = copy,
            )
            watchAlbums(account, preselect = albumId)
        }
    }

    fun dismiss() {
        sheet.value = null
        albumsJob?.cancel()
    }

    fun chooseAccount(id: AccountId) {
        val current = sheet.value ?: return
        val account = current.accounts.firstOrNull { it.id == id } ?: return
        viewModelScope.launch {
            val folder = queue.destination(account)
            // Albums belong to an account: the choice does not carry over.
            sheet.update {
                it?.copy(account = account, folder = folder, browser = null, albums = null, album = null)
            }
            watchAlbums(account, preselect = null)
        }
    }

    /**
     * Shows the albums of [account] in the sheet while it is open (none where the server has no Photos albums), and
     * reads the list from the server when it was not read for a while; [preselect] is chosen once it is listed.
     */
    private fun watchAlbums(account: Account, preselect: Long?) {
        albumsJob?.cancel()
        albumsJob = viewModelScope.launch {
            if (features.observe(account.id).first()?.photosDav != true) return@launch
            launch {
                runCatching { albums.refresh(account, force = false) }.exceptionOrNull()?.let {
                    if (it is CancellationException) throw it
                    PhotosLog.w(TAG, "Album list failed", it)
                }
            }
            var pending = preselect
            albums.albums(account.id).collect { list ->
                val choices = AlbumSorting.sorted(list, AlbumSortOrder.DATE, hasLastModified = false)
                    .map { AlbumChoice(it.id, it.name) }
                sheet.update { state ->
                    if (state == null || state.account.id != account.id) return@update state
                    val preselected = pending?.let { id -> choices.find { it.id == id } }
                    if (preselected != null) pending = null
                    // An album deleted meanwhile is no choice any more.
                    val kept = when (val album = state.album) {
                        is UploadAlbum.Existing -> album.takeIf { chosen -> choices.any { it.id == chosen.id } }
                        else -> album
                    }
                    state.copy(
                        albums = choices,
                        album = preselected?.let { UploadAlbum.Existing(it.id, it.name) } ?: kept,
                    )
                }
            }
        }
    }

    /** "Change" on the album row. */
    fun openAlbums() = sheet.update { it?.copy(choosingAlbum = true) }

    fun closeAlbums() = sheet.update { it?.copy(choosingAlbum = false) }

    /** An album of the list, or none with null. */
    fun chooseAlbum(id: Long?) = sheet.update { state ->
        val choice = id?.let { wanted -> state?.albums?.find { it.id == wanted } }
        state?.copy(album = choice?.let { UploadAlbum.Existing(it.id, it.name) }, choosingAlbum = false)
    }

    /** Why [name] can't be the new album's name; null when it can (AL-3). */
    fun albumNameError(name: String): AlbumNameError? =
        checkAlbumName(name, sheet.value?.albums.orEmpty().map { it.name })

    /** A new album with [name], created when the files are queued. */
    fun newAlbum(name: String) {
        if (albumNameError(name) != null) return
        sheet.update { it?.copy(album = UploadAlbum.New(name.trim()), choosingAlbum = false) }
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

    /**
     * "Upload" in the sheet: adds the files to the queue; the worker takes it from there. With an album, each file is
     * added to it once uploaded (a new album is created first, offline first).
     */
    fun confirm() {
        val current = sheet.value?.takeIf { !it.adding } ?: return
        sheet.value = current.copy(adding = true)
        viewModelScope.launch {
            val albumId = when (val album = current.album) {
                is UploadAlbum.Existing -> album.id
                is UploadAlbum.New -> albums.create(current.account.id, album.name)
                null -> null
            }
            val added = queue.enqueue(current.account.id, current.uris, current.folder, current.copy, albumId)
            // Nothing could be read: no empty album is left behind.
            if (added == 0 && current.album is UploadAlbum.New && albumId != null) {
                albums.delete(current.account.id, albumId)
            }
            albumsJob?.cancel()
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
