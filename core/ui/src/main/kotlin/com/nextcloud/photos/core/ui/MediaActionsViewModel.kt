/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.data.media.DeviceExport
import com.nextcloud.photos.core.data.media.FolderExport
import com.nextcloud.photos.core.data.media.OriginalUris
import com.nextcloud.photos.core.data.media.Originals
import com.nextcloud.photos.core.data.offline.OfflineStore
import com.nextcloud.photos.core.logging.PhotosLog
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The share intent's type: the common MIME type, else the common top-level type with a wildcard, else any. */
internal fun shareMimeType(mimeTypes: List<String>): String {
    val distinct = mimeTypes.distinct()
    val topLevel = distinct.map { it.substringBefore('/') }.distinct().singleOrNull()
    return distinct.singleOrNull() ?: topLevel?.let { "$it/*" } ?: "*/*"
}

/** What share and save are doing: downloading originals, then a result for the UI. */
data class MediaActionsState(
    val preparing: Preparing? = null,
    /** Content URIs and MIME type to hand to the share sheet, once. */
    val share: ShareRequest? = null,
    /** Number of files saved to the device, for a message, once. */
    val saved: Int? = null,
    /** Number of files made available offline (positive) or removed from offline (negative), for a message, once. */
    val offline: Int? = null,
    /** Number of files exported to a folder, for a message, once. */
    val exported: Int? = null,
    /** An original to hand to another app ("Open with"), once. */
    val open: OpenRequest? = null,
    /** An original to hand to "Use as" (wallpaper, contact photo; VW-7A), once. */
    val use: OpenRequest? = null,
    val failed: Boolean = false,
    /** Sharing to other apps is allowed: not turned off by the device's management (`disableExternalSharing`). */
    val shareAllowed: Boolean = true,
)

data class Preparing(val done: Int, val total: Int, val progress: Float)

data class ShareRequest(val uris: List<Uri>, val mimeType: String)

/** "Open with" (SPEC §7.24): a content URI of `OriginalsProvider`, which serves the downloaded original. */
data class OpenRequest(val uri: Uri, val mimeType: String)

/**
 * Share (system share sheet with the originals) and "Save to device" (SPEC §7.3, VW-3), for the grid's selection
 * and the viewer. Originals are downloaded first, with progress and Cancel. Also "Make available offline" and
 * "Remove from offline" (SPEC §7.19).
 */
@HiltViewModel
class MediaActionsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val library: LibraryRepository,
    private val originals: Originals,
    private val export: DeviceExport,
    private val offline: OfflineStore,
    private val folderExport: FolderExport,
    managed: ManagedConfigurationRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(MediaActionsState())
    val state: StateFlow<MediaActionsState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            managed.configuration.collect { config ->
                _state.update { it.copy(shareAllowed = !config.disableExternalSharing) }
            }
        }
    }

    fun share(fileIds: List<Long>) {
        if (!_state.value.shareAllowed) return
        run(fileIds) { items, files ->
            val uris = files.map { FileProvider.getUriForFile(context, context.packageName + PROVIDER_SUFFIX, it) }
            _state.update { it.copy(share = ShareRequest(uris, shareMimeType(items.map { it.mimeType }))) }
        }
    }

    fun save(fileIds: List<Long>) = run(fileIds) { items, files ->
        items.zip(files).forEach { (item, file) -> export.save(item, file) }
        _state.update { it.copy(saved = items.size) }
    }

    /** "Export to folder": the originals, unchanged, into [tree] (a folder from the system folder picker). */
    fun export(tree: Uri, fileIds: List<Long>) = run(fileIds) { items, files ->
        items.zip(files).forEach { (item, file) -> folderExport.save(tree, item, file) }
        _state.update { it.copy(exported = items.size) }
    }

    /**
     * "Open with" (SPEC §7.24): downloads the original with progress, then hands another app a content URI of
     * [OriginalUris], which serves the downloaded file.
     */
    fun openWith(fileId: Long) {
        if (!_state.value.shareAllowed) return
        run(listOf(fileId)) { items, _ ->
            val item = items.single()
            val account = accounts.currentAccount.first() ?: return@run
            _state.update {
                it.copy(open = OpenRequest(OriginalUris.of(context, account.id, item.fileId), item.mimeType))
            }
        }
    }

    /**
     * "Use as" (VW-7A, as the system gallery): downloads the original with progress, then offers it as wallpaper,
     * contact photo or whatever other apps take (`ACTION_ATTACH_DATA`).
     */
    fun useAs(fileId: Long) {
        if (!_state.value.shareAllowed) return
        run(listOf(fileId)) { items, _ ->
            val item = items.single()
            val account = accounts.currentAccount.first() ?: return@run
            _state.update {
                it.copy(use = OpenRequest(OriginalUris.of(context, account.id, item.fileId), item.mimeType))
            }
        }
    }

    /** "Make available offline" (SPEC §7.19): downloaded in the background, within the Wi-Fi setting. */
    fun makeOffline(fileIds: List<Long>) {
        if (fileIds.isEmpty()) return
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            offline.pin(account.id, fileIds)
            _state.update { it.copy(offline = fileIds.size) }
        }
    }

    /** "Remove from offline": the copies are deleted at once. */
    fun removeOffline(fileIds: List<Long>) {
        if (fileIds.isEmpty()) return
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            offline.unpin(account.id, fileIds)
            _state.update { it.copy(offline = -fileIds.size) }
        }
    }

    fun cancel() {
        job?.cancel()
        _state.update { it.copy(preparing = null) }
    }

    fun consumed() = _state.update {
        it.copy(share = null, saved = null, offline = null, exported = null, open = null, use = null, failed = false)
    }

    private fun run(
        fileIds: List<Long>,
        then: suspend (List<com.nextcloud.photos.core.model.MediaItem>, List<java.io.File>) -> Unit,
    ) {
        if (fileIds.isEmpty() || job?.isActive == true) return
        job = viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val items = library.items(account.id, fileIds)
            _state.update { it.copy(preparing = Preparing(0, items.size, 0f), failed = false) }
            val result = runCatching {
                val files = items.mapIndexed { index, item ->
                    originals.get(account, item) { fraction ->
                        _state.update {
                            it.copy(preparing = Preparing(index, items.size, (index + fraction) / items.size))
                        }
                    }
                }
                then(items, files)
            }
            result.exceptionOrNull()?.let { PhotosLog.w(TAG, "Share or save failed", it) }
            _state.update {
                it.copy(
                    preparing = null,
                    failed =
                        result.isFailure && result.exceptionOrNull() !is kotlinx.coroutines.CancellationException,
                )
            }
        }
    }

    private companion object {
        const val TAG = "MediaActions"
        const val PROVIDER_SUFFIX = ".files"
    }
}
