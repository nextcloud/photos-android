/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumPhotos
import com.nextcloud.photos.core.data.cast.CastDevice
import com.nextcloud.photos.core.data.cast.CastState
import com.nextcloud.photos.core.data.cast.TvCast
import com.nextcloud.photos.core.data.connectivity.NetworkMonitor
import com.nextcloud.photos.core.data.editing.EditLibrary
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.media.AccountHttp
import com.nextcloud.photos.core.data.memories.MemoriesRepository
import com.nextcloud.photos.core.data.offline.OfflineCopy
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.data.outbox.PendingArchive
import com.nextcloud.photos.core.data.outbox.PendingDelete
import com.nextcloud.photos.core.data.search.SmartAlbumStore
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.data.sharing.PartnerSharing
import com.nextcloud.photos.core.domain.insights.InsightsFilter
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.ArchivePaths
import com.nextcloud.photos.core.model.MapSelection
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.MotionVideo
import com.nextcloud.photos.core.model.PhotoExif
import com.nextcloud.photos.core.model.PhotoFace
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.model.Tag
import com.nextcloud.photos.core.model.TimelineFilter
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

data class ViewerUiState(
    val account: Account? = null,
    /** The pager's context (VW-1): the timeline or an album, newest first; stacks are one page (VW-6). */
    val fileIds: List<Long> = emptyList(),
    /** Copies of each stack leader, leader first (VW-6). */
    val stacks: Map<Long, List<Long>> = emptyMap(),
    val loaded: Boolean = false,
    val chromeVisible: Boolean = true,
    val infoVisible: Boolean = false,
    val deleted: PendingDelete? = null,
    /** The last archive or unarchive (SPEC §7.13), while its Undo snackbar shows. */
    val archived: PendingArchive? = null,
    /** False while the device has no network: only previews saved on the device show (SPEC §6.3). */
    val online: Boolean = true,
    /** Zooming beyond the 4096 preview loads the original without asking ("Load originals automatically", §5.4). */
    val autoOriginals: Boolean = false,
)

/**
 * The photo the viewer opens with, and the album (AL-2), the folder (FS-1, FS-2, its path), the archive ([archive],
 * SPEC §7.13), the memory (ME-4, its id), the tag (TG-3) or the place or area of the map (MP-1, MP-2,
 * [MapSelection.encode]) it pages through; none: the timeline.
 */
data class ViewerStart(
    val fileId: Long,
    val albumId: Long? = null,
    val folder: String? = null,
    val archive: Boolean = false,
    val memory: String? = null,
    val tag: Long? = null,
    val map: String? = null,
    /** A person's photos (PE-3), by Recognize's cluster id. */
    val person: Long? = null,
    /** The results of a search (SR-2), its chips as [SearchFilter.encode] gives them. */
    val search: String? = null,
    /** A smart album's photos (SR-5), by its id. */
    val smartAlbum: String? = null,
    /** The photos of a bar of Insights (SPEC §7.8), as `InsightsFilter.encode` gives it. */
    val insights: String? = null,
)

/** A file kept offline (SPEC §7.19): its copy on the device, and whether the user made it available offline. */
data class OfflineState(val copy: OfflineCopy? = null, val pinned: Boolean = false)

/** Where the motion of a Live Photo or motion photo is: a whole video file, or [clip] of the photo itself. */
data class LiveMotion(val url: String, val clip: MotionVideo?)

/** The info pane's camera details while they load from the server. */
sealed interface ExifState {
    data object Loading : ExifState

    data class Loaded(val exif: PhotoExif) : ExifState

    /** Offline or a server error: the pane shows what the index knows. */
    data object Failed : ExifState
}

/** The full-screen viewer (SPEC §7.2) over the timeline. */
// One function per viewer action, and what they need; the screen has a single ViewModel (MVVM).
@Suppress("TooManyFunctions", "LongParameterList")
@HiltViewModel(assistedFactory = ViewerViewModel.Factory::class)
class ViewerViewModel @AssistedInject constructor(
    @Assisted private val start: ViewerStart,
    accounts: AccountRepository,
    private val library: LibraryRepository,
    private val outbox: Outbox,
    private val http: AccountHttp,
    private val media: ViewerMedia,
    settings: SettingsRepository,
    network: NetworkMonitor,
    private val albumPhotos: AlbumPhotos,
    private val memories: MemoriesRepository,
    private val cast: TvCast,
    private val smartAlbums: SmartAlbumStore,
    private val edits: EditLibrary,
    private val partners: PartnerSharing,
) : ViewModel() {
    private val archives get() = media.archives

    /** Creates the viewer for the photo it opens with; the pager starts there and pages the timeline or [albumId]. */
    @AssistedFactory
    interface Factory {
        fun create(start: ViewerStart): ViewerViewModel
    }

    val initialFileId: Long get() = start.fileId

    /**
     * [fileId] has a "Then and now" (as iOS `ThenAndNowMenuItem`): photos within 100 m of it span two years or more;
     * the menu offers it then.
     */
    suspend fun hasThenAndNow(fileId: Long): Boolean {
        val current = account.first() ?: return false
        return media.places.thenAndNowSpot(current.id, fileId) != null
    }

    /**
     * [fileId] has an edit (SPEC §7.16): the viewer shows the edited previews, and not the original's tiles beyond
     * the 4096 preview, which would show it unedited.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun edited(fileId: Long): Flow<Boolean> = account.flatMapLatest { current ->
        current?.let { edits.recipes(it.id).map { recipes -> recipes[fileId]?.edits?.isIdentity == false } }
            ?: flowOf(false)
    }.distinctUntilChanged()
    private val albumId = start.albumId

    /** The folder the viewer pages through (FS-1, FS-2); "Show in folder" (FS-3) is not offered for it. */
    val folder: String? get() = start.folder

    /** The viewer pages through an album: its photos can become the album's cover (AL-7). */
    val inAlbum: Boolean get() = albumId != null

    private val ui = MutableStateFlow(ViewerUiState())
    private val account = accounts.currentAccount

    private val stackSimilar = settings.settings.map { it.stackSimilar }.distinctUntilChanged()

    private val entries = combine(account, stackSimilar) { account, stack -> account to stack }
        .flatMapLatest { (account, stack) ->
            when {
                account == null -> flowOf(null)

                // An album's photos, in the order its grid shows them (AL-2).
                albumId != null -> albumPhotos.timeline(account.id, albumId)

                // A folder's photos, newest first as its grid (FS-1, FS-2).
                start.folder != null -> library.folderTimeline(account.id, start.folder)

                // A tag's photos, newest first as its grid (TG-3).
                start.tag != null -> library.tagTimeline(account.id, start.tag)

                // A person's photos, newest first as their grid (PE-3).
                start.person != null -> library.personTimeline(account.id, start.person)

                // The archive's photos (SPEC §7.13), in the order its grid shows them.
                start.archive -> library.archive(account.id)

                // A memory's photos, oldest first as its grid (ME-4).
                start.memory != null -> memories.timeline(account.id, start.memory)

                // A search's results, as their grid (SR-2).
                start.search != null -> library.searchTimeline(account.id, SearchFilter.decode(start.search).orEmpty())

                // A smart album's photos, as its grid (SR-5).
                start.insights != null -> InsightsFilter.decode(start.insights)
                    ?.let { library.insightsTimeline(account.id, it) } ?: flowOf(emptyList())

                start.smartAlbum != null -> flow {
                    val album = smartAlbums.album(account.id, start.smartAlbum)
                    if (album == null) emit(emptyList()) else emitAll(library.smartAlbumTimeline(account.id, album))
                }

                // A place's or a map area's photos, as their grid (MP-1, MP-2).
                start.map != null -> when (val map = MapSelection.decode(start.map)) {
                    is MapSelection.OfPlace -> library.placeTimeline(account.id, map.name)
                    is MapSelection.OfArea -> library.areaTimeline(account.id, map.area)
                    is MapSelection.OfCountry -> library.countryTimeline(account.id, map)
                    null -> flowOf(emptyList())
                }

                // The Library's photos, partner photos (SH-8) left out while the Library hides them.
                else -> partners.applyTo(account.id, library.timeline(account.id, TimelineFilter.ALL, stack))
            }
        }

    /** The album paged through was shared with the user (SH-3): its cover is not theirs to choose. */
    val albumShared: StateFlow<Boolean> = account.flatMapLatest { account ->
        if (account == null || albumId == null) flowOf(false) else albumPhotos.sharedWithMe(account.id, albumId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    private val autoOriginals = combine(settings.settings, network.metered) { settings, metered ->
        settings.loadOriginals.automatic(metered)
    }.distinctUntilChanged()

    val state: StateFlow<ViewerUiState> = combine(ui, account, entries, network.online, autoOriginals) {
            ui,
            account,
            entries,
            online,
            autoOriginals,
        ->
        ui.copy(
            online = online,
            autoOriginals = autoOriginals,
            account = account,
            fileIds = entries.orEmpty().map { it.fileId },
            stacks = entries.orEmpty().filter { it.stackMembers.isNotEmpty() }.associate { it.fileId to it.allFileIds },
            loaded = entries != null,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ViewerUiState())

    fun item(fileId: Long): Flow<MediaItem?> =
        account.flatMapLatest { if (it == null) flowOf(null) else library.item(it.id, fileId) }

    /**
     * [fileId] kept offline (SPEC §7.19): its copy, whatever its version (the page uses it when it is the current
     * version, or any version while the device is offline), and whether the user pinned it (the menu offers to remove
     * it then).
     */
    fun offline(fileId: Long): Flow<OfflineState> = account.flatMapLatest {
        if (it == null) {
            flowOf(OfflineState())
        } else {
            combine(
                media.offline.observeCopy(it.id, fileId),
                media.offline.observePinned(it.id, fileId),
                ::OfflineState,
            )
        }
    }

    /** The photo's tags for the info pane (SPEC §7.10), as known on the device. */
    fun tags(fileId: Long): Flow<List<Tag>> =
        account.flatMapLatest { if (it == null) flowOf(emptyList()) else media.tags.tagsOf(it.id, fileId) }

    /** Reads the photo's tags from the server (the info pane opened); offline the known ones stay. */
    suspend fun refreshTags(item: MediaItem) {
        val account = account.first() ?: return
        val result = runCatching { media.tags.refreshTagsOf(account, item.fileId) }
        result.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    /**
     * The faces Recognize found in [item] for the info pane's People (as iOS `InfoPanel`), where the server has
     * Recognize; none for videos, offline or when the server fails.
     */
    suspend fun faces(item: MediaItem): List<PhotoFace> {
        val account = account.first() ?: return emptyList()
        if (item.kind != MediaKind.IMAGE ||
            media.features.observeCurrent(account)?.recognize != true
        ) {
            return emptyList()
        }
        val result = runCatching { media.people.faces(account, item) }
        result.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
        return result.getOrDefault(emptyList())
    }

    /** All copies of the stack [leaderId] heads, or just it; "Tags…" acts on all of them (TL-6). */
    fun filesOf(leaderId: Long): List<Long> = stackOf(leaderId)

    /** The page a file is shown on: the stack it is a copy of (VW-6), else itself. */
    fun leaderOf(fileId: Long): Long = state.value.stacks.entries.firstOrNull { fileId in it.value }?.key ?: fileId

    suspend fun httpClient(): OkHttpClient? = account.first()?.let { http.client(it) }

    suspend fun davUrl(item: MediaItem): String? = account.first()?.let { http.davUrl(it, item.path) }

    /**
     * The original of [item] for zooming beyond the 4096 preview (SPEC §5.4), from the cache or downloaded with
     * [onProgress]; null when it could not be loaded (offline, server error).
     */
    suspend fun original(item: MediaItem, onProgress: (Float) -> Unit): java.io.File? {
        val account = account.first() ?: return null
        val result = runCatching { media.originals.get(account, item, onProgress) }
        result.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
        return result.getOrNull()
    }

    /** Camera details for the info pane, read from the server once per photo version (SPEC §7.4). */
    suspend fun exif(item: MediaItem): ExifState {
        val account = account.first() ?: return ExifState.Failed
        val result = runCatching { media.exif.exif(account, item) }
        result.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
        return result.fold(onSuccess = { ExifState.Loaded(it) }, onFailure = { ExifState.Failed })
    }

    /**
     * The motion of a photo, played on long press (SPEC §5.4): the video half of an iOS Live Photo, or the video
     * embedded in an Android motion photo (found by reading the photo's header once; JPEG only).
     */
    suspend fun liveMotion(item: MediaItem): LiveMotion? {
        val account = account.first() ?: return null
        val peer = item.livePhotoPeer
        return if (peer != null) {
            library.items(account.id, listOf(peer)).firstOrNull()
                ?.let { video -> LiveMotion(http.davUrl(account, video.path), clip = null) }
        } else {
            media.probes.motionVideo(account, item)?.let { clip -> LiveMotion(http.davUrl(account, item.path), clip) }
        }
    }

    /** The player knows the duration: keep it for the grid's badge when the header could not tell (iOS §5.5.3). */
    fun recordDuration(item: MediaItem, durationMs: Long) {
        viewModelScope.launch { account.first()?.let { media.probes.recordDuration(it, item, durationMs) } }
    }

    /** Chromecast (SPEC §7.2, gplay only): the Cast button and what the TV shows. */
    val castState: StateFlow<CastState> = cast.state

    fun startCastDiscovery(): AutoCloseable = cast.startDiscovery()

    fun connectCast(device: CastDevice) = cast.connect(device)

    fun disconnectCast() = cast.disconnect()

    /** Shows [item] on the TV while casting: paging in the viewer follows on the TV. */
    suspend fun showOnTv(item: MediaItem) {
        val account = account.first() ?: return
        // A photo the TV can't get (offline, server error) leaves the last one there.
        val result = runCatching { cast.show(account, item) }
        result.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    fun toggleChrome() = ui.value.let { ui.value = it.copy(chromeVisible = !it.chromeVisible) }

    fun showInfo(visible: Boolean) {
        ui.value = ui.value.copy(infoVisible = visible)
    }

    /** All copies of the stack [leaderId] heads, or just it. Favourite and delete act on all of them (TL-6). */
    private fun stackOf(leaderId: Long): List<Long> = state.value.stacks[leaderId] ?: listOf(leaderId)

    /** "Use as album cover" (AL-7): kept in the covers file shared with iOS, and on the server where it has covers. */
    fun useAsAlbumCover(fileId: Long) {
        val album = albumId ?: return
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            albumPhotos.useAsCover(current, album, fileId)
        }
    }

    fun toggleFavorite(item: MediaItem, leaderId: Long = item.fileId) {
        val account = state.value.account ?: return
        viewModelScope.launch { outbox.setFavorite(account.id, stackOf(leaderId), !item.favorite) }
    }

    fun delete(leaderId: Long) {
        val account = state.value.account ?: return
        viewModelScope.launch {
            val pending = outbox.delete(account.id, stackOf(leaderId))
            ui.value = ui.value.copy(deleted = pending)
        }
    }

    /** Archives the photo (all copies of its stack, TL-6), or unarchives it when it is archived (SPEC §7.13). */
    fun archive(item: MediaItem, leaderId: Long = item.fileId) {
        val account = state.value.account ?: return
        viewModelScope.launch {
            val pending = archives.archive(account, stackOf(leaderId), archive = !ArchivePaths.isArchived(item.path))
            if (pending.count > 0) ui.value = ui.value.copy(archived = pending)
        }
    }

    fun undoArchive() {
        val pending = ui.value.archived ?: return
        val account = state.value.account ?: return
        ui.value = ui.value.copy(archived = null)
        viewModelScope.launch { archives.undo(account, pending) }
    }

    fun dismissArchived() {
        ui.value = ui.value.copy(archived = null)
    }

    fun undoDelete() {
        val pending = ui.value.deleted ?: return
        ui.value = ui.value.copy(deleted = null)
        viewModelScope.launch { outbox.undo(pending) }
    }

    fun dismissDeleted() {
        ui.value = ui.value.copy(deleted = null)
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
