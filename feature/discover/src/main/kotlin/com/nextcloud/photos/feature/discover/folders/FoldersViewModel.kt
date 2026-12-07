/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.folders

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.connectivity.NetworkMonitor
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.folders.FolderRepository
import com.nextcloud.photos.core.data.library.TimelineFolders
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Folder
import com.nextcloud.photos.core.model.FolderPaths
import com.nextcloud.photos.core.model.FolderView
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A folder of the Folders or "Shared with you" view with its subfolders (FS-1, FS-2). */
data class FoldersUiState(
    val view: FolderView = FolderView.FOLDERS,
    val path: String = FolderPaths.ROOT,
    /** The folder as last read; null until it was. */
    val folder: Folder? = null,
    /** Its subfolders that hold photos or videos, by name. */
    val subfolders: List<Folder> = emptyList(),
    val online: Boolean = true,
    /** "Share via Nextcloud" (SH-7): the server has the Sharing app's API. */
    val sharingApi: Boolean = false,
    /** The timeline folders (TL-7); null while not known. */
    val timelineFolders: List<String>? = null,
    /** "Show in Library" is being saved. */
    val addingToLibrary: Boolean = false,
) {
    val isRoot: Boolean get() = path == FolderPaths.ROOT

    /** Files can be uploaded into it: a real folder the user may add to ("Shared with you" itself is none). */
    val canUpload: Boolean
        get() = !(isRoot && view == FolderView.SHARED) && folder?.canUpload != false

    /** "Share via Nextcloud" for the folder itself. */
    val canShare: Boolean get() = sharingApi && folder?.fileId != null && folder.canShare

    /** The folder's photos are in the Library: it is, or is below, a timeline folder (TL-7). */
    val inLibrary: Boolean
        get() = timelineFolders.orEmpty().any { root ->
            val normalized = FolderPaths.normalize(root)
            normalized == FolderPaths.ROOT || path == normalized || path.startsWith("$normalized/")
        }

    /**
     * "Show in Library" (FS-3): an own folder outside the timeline folders can become one. Received shares are partner
     * sharing (SH-8), not this.
     */
    val canShowInLibrary: Boolean
        get() = view == FolderView.FOLDERS && !isRoot && timelineFolders != null && !inLibrary &&
            folder?.isSharedWithUser != true && !addingToLibrary
}

/** What a folder action did, for a message. */
enum class FolderEvent { SHOWN_IN_LIBRARY, SHOW_IN_LIBRARY_FAILED }

/**
 * The subfolders of a folder in the Folders or "Shared with you" view (FS-1, FS-2), from the library database; the
 * folder's grid (another feature) reads it from the server. Mosaics the server does not send are read here.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class FoldersViewModel @Inject constructor(
    accounts: AccountRepository,
    private val folders: FolderRepository,
    features: ServerFeaturesRepository,
    private val timeline: TimelineFolders,
    network: NetworkMonitor,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val source = MutableStateFlow(
        savedState.get<String>(KEY_PATH)?.let {
            FolderView.valueOf(savedState[KEY_VIEW] ?: FolderView.FOLDERS.name) to
                it
        },
    )
    private val account = accounts.currentAccount

    private val folder = combine(account, source) { account, source -> account to source }
        .flatMapLatest { (account, source) ->
            if (account == null ||
                source == null
            ) {
                flowOf(null)
            } else {
                folders.folder(account.id, source.first, source.second)
            }
        }

    private val subfolders = combine(account, source) { account, source -> account to source }
        .flatMapLatest { (account, source) ->
            if (account == null || source == null) {
                flowOf(emptyList())
            } else {
                folders.subfolders(account.id, source.first, source.second)
            }
        }

    private val sharingApi = account.flatMapLatest { account ->
        if (account == null) flowOf(false) else features.observe(account.id).map { it?.sharingApi == true }
    }.distinctUntilChanged()

    private val timelineFolders = account.flatMapLatest { account ->
        if (account == null) flowOf(null) else features.observe(account.id).map { it?.photos?.sourceFolders }
    }.distinctUntilChanged()

    private val adding = MutableStateFlow(false)
    private val events = Channel<FolderEvent>(Channel.BUFFERED)

    /** Messages of finished actions ("Show in Library"). */
    val event: Flow<FolderEvent> = events.receiveAsFlow()

    val state: StateFlow<FoldersUiState> = combine(source, folder, subfolders, network.online, sharingApi) {
            source,
            folder,
            subfolders,
            online,
            sharingApi,
        ->
        FoldersUiState(
            view = source?.first ?: FolderView.FOLDERS,
            path = source?.second ?: FolderPaths.ROOT,
            folder = folder,
            subfolders = subfolders,
            online = online,
            sharingApi = sharingApi,
        )
    }.combine(timelineFolders) { state, folders ->
        state.copy(timelineFolders = folders)
    }.combine(adding) { state, adding ->
        state.copy(addingToLibrary = adding)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), FoldersUiState())

    init {
        // Mosaics of subfolders the server named without photos (no extended API), once per folder version.
        viewModelScope.launch {
            combine(subfolders.map { list -> list.map { it.path to it.etag } }.distinctUntilChanged(), network.online) {
                    list,
                    online,
                ->
                list.takeIf { online }
            }.filterNotNull().filter { it.isNotEmpty() }.collectLatest { loadPreviews() }
        }
    }

    /** Shows the folder [path] of [view]. */
    fun setFolder(view: FolderView, path: String) {
        val normalized = FolderPaths.normalize(path)
        if (source.value == view to normalized) return
        savedState[KEY_VIEW] = view.name
        savedState[KEY_PATH] = normalized
        source.value = view to normalized
    }

    /** "Show in Library" (FS-3): adds the folder to the timeline folders, which re-indexes the Library (TL-7). */
    fun showInLibrary() {
        val current = state.value
        if (!current.canShowInLibrary) return
        val roots = current.timelineFolders ?: return
        adding.value = true
        viewModelScope.launch {
            val event = try {
                val account = account.first() ?: return@launch
                timeline.set(account, roots + current.path)
                FolderEvent.SHOWN_IN_LIBRARY
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                PhotosLog.w(TAG, "Show in Library failed", e)
                FolderEvent.SHOW_IN_LIBRARY_FAILED
            } finally {
                adding.value = false
            }
            events.send(event)
        }
    }

    private suspend fun loadPreviews() {
        val current = account.first() ?: return
        val (view, path) = source.value ?: return
        try {
            folders.loadPreviews(current, view, path)
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            PhotosLog.w(TAG, "Folder mosaics failed", e)
        }
    }

    private companion object {
        const val TAG = "Folders"
        const val KEY_VIEW = "view"
        const val KEY_PATH = "path"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
