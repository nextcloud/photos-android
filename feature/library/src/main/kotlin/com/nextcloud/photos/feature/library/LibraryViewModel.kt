/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.backup.BackupCommands
import com.nextcloud.photos.core.backup.NotBackedUpSource
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.albums.AlbumSortOrders
import com.nextcloud.photos.core.data.connectivity.NetworkMonitor
import com.nextcloud.photos.core.data.editing.EditLooks
import com.nextcloud.photos.core.data.editing.PastedEdits
import com.nextcloud.photos.core.data.folders.FolderRepository
import com.nextcloud.photos.core.data.library.ArchiveRepository
import com.nextcloud.photos.core.data.library.LaunchSyncGate
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.data.library.SyncReason
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.data.media.MediaProbes
import com.nextcloud.photos.core.data.memories.MemoriesRepository
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.data.outbox.PendingArchive
import com.nextcloud.photos.core.data.outbox.PendingDelete
import com.nextcloud.photos.core.data.people.PeopleRepository
import com.nextcloud.photos.core.data.search.SmartAlbumStore
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.data.sharing.PartnerSharing
import com.nextcloud.photos.core.data.tags.CullingRepository
import com.nextcloud.photos.core.data.tags.TagRepository
import com.nextcloud.photos.core.domain.backup.DeviceTimeline
import com.nextcloud.photos.core.domain.editing.EditPreset
import com.nextcloud.photos.core.domain.editing.EditRecipe
import com.nextcloud.photos.core.domain.insights.InsightsFilter
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import com.nextcloud.photos.core.domain.zoom.LibrarySummary
import com.nextcloud.photos.core.editing.LookBatch
import com.nextcloud.photos.core.editing.LookBatchResult
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumPhotosSortOrder
import com.nextcloud.photos.core.model.CullingFilter
import com.nextcloud.photos.core.model.CullingMark
import com.nextcloud.photos.core.model.DeviceMediaIds
import com.nextcloud.photos.core.model.Folder
import com.nextcloud.photos.core.model.FolderPaths
import com.nextcloud.photos.core.model.FolderView
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.MapSelection
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.Tag
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.feature.library.grid.groupingFor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId
import javax.inject.Inject

data class LibraryUiState(
    val account: Account? = null,
    val filter: TimelineFilter = TimelineFilter.ALL,
    val columns: Int = DEFAULT_COLUMNS,
    val items: List<GridItem> = emptyList(),
    /** False until the first result from the index arrived (skeleton instead of the empty state). */
    val loaded: Boolean = false,
    val sync: SyncStatus = SyncStatus(),
    val selection: Set<Long> = emptySet(),
    /** The last delete, while its Undo snackbar shows. */
    val deleted: DeletedNotice? = null,
    /** Years, months, days or all photos (SPEC §6.4). */
    val zoom: LibraryZoomLevel = LibraryZoomLevel.ALL,
    /** The years, months and days of the same entries as [items], with their key photos. */
    val summary: LibrarySummary = LibrarySummary.EMPTY,
    /** False while the device has no network (SPEC §6.3 offline banner). */
    val online: Boolean = true,
    /**
     * The album shown, when this is an album (AL-2); [sync] then is the reading of its content. While [picking], the
     * album the photos are picked for.
     */
    val album: Album? = null,
    /** The picker inside an album (AL-4): the library's own photos not in [album] yet, always selecting. */
    val picking: Boolean = false,
    /** While [picking]: photos of the library left out because they are shared with the user. */
    val sharedLeftOut: Int = 0,
    /** The folder shown, when this is a folder of the Folders or "Shared with you" view (FS-1, FS-2). */
    val folderSource: FolderSource? = null,
    /** That folder as last read; null until it was. */
    val folder: Folder? = null,
    /** The archived photos instead of the timeline (SPEC §7.13). */
    val archive: Boolean = false,
    /** The tag whose photos the grid shows (TG-3), by id; [tag] once it is known. */
    val tagId: Long? = null,
    val tag: Tag? = null,
    /** The person whose photos the grid shows (PE-3), by Recognize's cluster id. */
    val personId: Long? = null,
    /** The last archive or unarchive, while its Undo snackbar shows. */
    val archived: ArchivedNotice? = null,
    /** The last Paste Edits on a selection, while its Undo snackbar shows (SPEC §7.16). */
    val pasted: PastedEdits? = null,
    /** Copy Edits took a look: Paste Edits is offered for a selection (SPEC §7.16, as iOS's grid menu). */
    val canPasteEdits: Boolean = false,
    /** The presets "Apply Preset" offers for a selection (SPEC §7.16): built-in ones, then the user's. */
    val presets: List<EditPreset> = emptyList(),
    /** A look being written into files ("Apply Edits to the File"), with Cancel; null otherwise. */
    val lookProgress: LookProgress? = null,
    /** The last look on a selection that wrote files, while its snackbar shows. */
    val lookResult: LookBatchResult? = null,
    /** The id of the memory shown, when this is a memory's photos (SPEC §7.12 ME-4). */
    val memoryId: String? = null,
    /** That memory; null while loading and once it is gone (another day, its photos deleted). */
    val memory: Memory? = null,
    /** The place or area of the map shown, when this is its photos (MP-1, MP-2). */
    val mapSelection: MapSelection? = null,
    /** The id of the smart album shown, when this is its photos (SR-5). */
    val smartAlbumId: String? = null,
    /** The bar of Insights shown, when this is its photos (SPEC §7.8), as `InsightsFilter.encode` gives it. */
    val insights: String? = null,
    /** The Library's ratings and flags filter (SPEC §7.8). */
    val culling: CullingFilter = CullingFilter.All,
    /** "Delete rejected…" waiting for its confirmation. */
    val rejected: RejectedPrompt? = null,
    /** Partner photos (SH-8) shown in the Library; null while the account has no partner folders. */
    val partnerPhotos: Boolean? = null,
) {
    /** A folder's, a memory's, the map's or a person's photos: the app gives the title, actions and empty state. */
    val slotted: Boolean
        get() = folderSource != null || memoryId != null || mapSelection != null || personId != null ||
            smartAlbumId != null || insights != null

    /** A memory's, the map's, a smart album's or a bar of Insights' photos: the app gives the title alone. */
    val titledBySlots: Boolean
        get() = memoryId != null || mapSelection != null || smartAlbumId != null || insights != null

    val photoCount: Int get() = items.count { it is GridItem.Photo }

    /** What fills the screen (SPEC §6.3): the photos, or a loading, empty, offline or error state. */
    val content: LibraryContent
        get() {
            val failure = sync.failure
            val neverSynced = sync.lastSuccess == null
            return when {
                !loaded -> LibraryContent.Blank

                items.isNotEmpty() -> LibraryContent.Photos

                !online && neverSynced -> LibraryContent.Offline

                sync.running && sync.initial -> LibraryContent.FirstSync

                // Until the first sync of this session ends, an empty index means "not loaded yet".
                neverSynced && (failure == null || sync.running) -> LibraryContent.FirstSync

                failure != null && !(failure == NetworkFailure.UNREACHABLE && !online) -> LibraryContent.Failed(failure)

                else -> LibraryContent.Empty
            }
        }

    /** The strip above photos or the empty state: offline, or the last sync failed (SPEC §6.3). */
    val banner: LibraryBanner?
        get() {
            val failure = sync.failure
            val content = content
            return when {
                content !is LibraryContent.Photos && content !is LibraryContent.Empty -> null

                !online -> LibraryBanner.Offline

                // A rejected login has its own banner with "Log in again" and "Remove" (SPEC §4.3).
                failure != null && failure != NetworkFailure.UNAUTHORIZED && !sync.running ->
                    LibraryBanner.Failed(failure)

                else -> null
            }
        }

    companion object {
        const val DEFAULT_COLUMNS = 4
    }
}

/** A folder of the Folders or "Shared with you" view whose photos the grid shows (FS-1, FS-2). */
data class FolderSource(val view: FolderView, val path: String)

/** What the Library shows instead of, or as, its photos (SPEC §6.3). */
sealed interface LibraryContent {
    /** The index has not answered yet (a few milliseconds); nothing, to avoid a flash of the empty state. */
    data object Blank : LibraryContent

    data object Photos : LibraryContent

    /** The first sync is running: skeleton with how many photos were found. */
    data object FirstSync : LibraryContent

    /** No network and nothing synced yet. */
    data object Offline : LibraryContent

    /** Nothing to show because the sync failed. */
    data class Failed(val failure: NetworkFailure) : LibraryContent

    /** Synced, and there is nothing in this view (no photos yet, no favourites, …). */
    data object Empty : LibraryContent
}

/** The strip above the content (SPEC §6.3). */
sealed interface LibraryBanner {
    data object Offline : LibraryBanner

    data class Failed(val failure: NetworkFailure) : LibraryBanner
}

/** "N items deleted" or "N items removed from the album" with Undo (SPEC §7.3, AL-5). */
data class DeletedNotice(val count: Int, val pending: PendingDelete, val fromAlbum: Boolean = false)

/** "Delete rejected…" (SPEC §7.8): the rejected photos to delete after a confirmation, or that there are none. */
sealed interface RejectedPrompt {
    data object NoneRejected : RejectedPrompt

    data class Confirm(val fileIds: List<Long>) : RejectedPrompt
}

/** The ratings filter kept across process death (SPEC §7.8). */
internal object LibraryCulling {
    private const val RATING = "rating:"

    fun encode(filter: CullingFilter): String = when (filter) {
        CullingFilter.All -> "all"
        CullingFilter.Picks -> "picks"
        CullingFilter.Rejected -> "rejected"
        CullingFilter.Unflagged -> "unflagged"
        CullingFilter.NotRejected -> "notRejected"
        is CullingFilter.Rating -> RATING + filter.atLeast
        CullingFilter.Unrated -> "unrated"
    }

    fun decode(value: String?): CullingFilter = when {
        value == null -> CullingFilter.All

        value.startsWith(RATING) -> value.removePrefix(RATING).toIntOrNull()?.let(CullingFilter::Rating)
            ?: CullingFilter.All

        else -> listOf(
            CullingFilter.Picks,
            CullingFilter.Rejected,
            CullingFilter.Unflagged,
            CullingFilter.NotRejected,
            CullingFilter.Unrated,
        ).firstOrNull { encode(it) == value } ?: CullingFilter.All
    }
}

/** "N items archived" or "N items unarchived" with Undo (SPEC §7.13). */
data class ArchivedNotice(val pending: PendingArchive) {
    val count: Int get() = pending.count
    val unarchived: Boolean get() = !pending.archived
}

/** The Library tab: timeline with filters (TL-1), sections (TL-2) and pull to refresh with sync status (TL-5). */
// The Library, the collections, albums and the album picker share this screen.
@Suppress("LongParameterList", "TooManyFunctions")
@HiltViewModel
class LibraryViewModel @Inject constructor(
    accounts: AccountRepository,
    private val library: LibraryRepository,
    private val albums: AlbumRepository,
    private val folders: FolderRepository,
    private val sync: LibrarySync,
    private val outbox: Outbox,
    private val probes: MediaProbes,
    private val settings: SettingsRepository,
    private val savedState: SavedStateHandle,
    network: NetworkMonitor,
    orders: AlbumSortOrders,
    private val device: NotBackedUpSource,
    private val backup: BackupCommands,
    private val archives: ArchiveRepository,
    private val memories: MemoriesRepository,
    private val tags: TagRepository,
    private val people: PeopleRepository,
    private val smartAlbums: SmartAlbumStore,
    private val looks: EditLooks,
    private val culling: CullingRepository,
    private val lookBatch: LookBatch,
    private val partners: PartnerSharing,
    private val launchGate: LaunchSyncGate,
) : ViewModel() {

    private val online = network.online

    private val selection = MutableStateFlow<Set<Long>>(emptySet())
    private val deleted = MutableStateFlow<DeletedNotice?>(null)
    private val archived = MutableStateFlow<ArchivedNotice?>(null)
    private val pasted = MutableStateFlow<PastedEdits?>(null)
    private val lookProgress = MutableStateFlow<LookProgress?>(null)
    private val lookResult = MutableStateFlow<LookBatchResult?>(null)
    private var lookJob: Job? = null
    private val archive = MutableStateFlow(savedState[KEY_ARCHIVE] ?: false)
    private val tagId = MutableStateFlow<Long?>(savedState[KEY_TAG])
    private val personId = MutableStateFlow<Long?>(savedState[KEY_PERSON])

    private val filter = MutableStateFlow(savedState[KEY_FILTER] ?: TimelineFilter.ALL)

    /** The Library's ratings and flags filter (SPEC §7.8, as iOS's "Ratings and Flags" menu). */
    private val cullingFilter = MutableStateFlow(LibraryCulling.decode(savedState[KEY_CULLING]))
    private val rejected = MutableStateFlow<RejectedPrompt?>(null)
    private val albumId = MutableStateFlow<Long?>(savedState[KEY_ALBUM])
    private val pickerAlbum = MutableStateFlow<Long?>(savedState[KEY_PICKER])
    private val folderSource = MutableStateFlow(
        savedState.get<String>(KEY_FOLDER_PATH)?.let { path ->
            FolderSource(FolderView.valueOf(savedState[KEY_FOLDER_VIEW] ?: FolderView.FOLDERS.name), path)
        },
    )
    private val memoryId = MutableStateFlow<String?>(savedState[KEY_MEMORY])
    private val smartAlbumId = MutableStateFlow<String?>(savedState[KEY_SMART])
    private val insights = MutableStateFlow<String?>(savedState[KEY_INSIGHTS])
    private val mapSelection = MutableStateFlow(savedState.get<String>(KEY_MAP)?.let(MapSelection::decode))
    private val columns = MutableStateFlow(savedState[KEY_COLUMNS] ?: LibraryUiState.DEFAULT_COLUMNS)
    private val account = accounts.currentAccount
    private val albumContent = ContentLoader<Long>(viewModelScope, account) { account, id ->
        albums.refreshContent(account, id)
    }
    private val albumStatus = albumContent.status
    private val folderContent = ContentLoader<FolderSource>(viewModelScope, account) { account, source ->
        folders.refresh(account, source.view, source.path)
    }
    private val tagContent = ContentLoader<Long>(viewModelScope, account) { account, id ->
        tags.refreshContent(account, id)
    }
    private val personContent = ContentLoader<Long>(viewModelScope, account) { account, id ->
        people.refreshContent(account, id)
    }

    /** Whether partner photos show (SH-8); null without partner folders. */
    private val partnerPhotos = account.flatMapLatest { account ->
        if (account == null) {
            flowOf(null)
        } else {
            partners.settings(account.id).map { settings ->
                settings.showInLibrary.takeIf { settings.folders.isNotEmpty() }
            }
        }
    }.distinctUntilChanged()

    private val stackSimilar = settings.settings.map { it.stackSimilar }.distinctUntilChanged()

    /**
     * The stored level (remembered on the device and shared by the Library and the collections, as iOS
     * `libraryZoomLevel`); a level just chosen shows at once, until the settings file has it.
     */
    private val storedZoom = settings.settings.map { it.libraryZoomLevel }.distinctUntilChanged()
    private val chosenZoom = MutableStateFlow<LibraryZoomLevel?>(null)
    private val zoom = combine(storedZoom, chosenZoom) { stored, chosen -> chosen ?: stored }.distinctUntilChanged()

    /** An album's photos are oldest first unless the user chose otherwise (AL-2, `albumPhotosSortOrder`). */
    private val photoOrder = account.flatMapLatest { account ->
        if (account == null) flowOf(AlbumPhotosSortOrder.DEFAULT) else orders.photos(account.id)
    }

    private val items = combine(account, filter, columns, stackSimilar, albumId) {
            account,
            filter,
            columns,
            stack,
            album,
        ->
        Query(account, filter, groupingFor(columns), stack, album)
    }.combine(photoOrder) { query, order -> query.copy(photoOrder = order) }
        .combine(pickerAlbum) { query, picker -> query.copy(pickFor = picker) }
        .combine(folderSource) { query, folder -> query.copy(folder = folder?.path) }
        .combine(archive) { query, archive -> query.copy(archive = archive) }
        .combine(memoryId) { query, memory -> query.copy(memory = memory) }
        .combine(tagId) { query, tag -> query.copy(tag = tag) }
        .combine(mapSelection) { query, map -> query.copy(map = map) }
        .combine(personId) { query, person -> query.copy(person = person) }
        .combine(smartAlbumId) { query, smart -> query.copy(smartAlbum = smart) }
        .combine(insights) { query, insights -> query.copy(insights = insights) }
        .combine(cullingFilter) { query, culling -> query.copy(culling = culling) }
        // Most column changes keep the grouping (days or months): the timeline stays as it is.
        .distinctUntilChanged()
        .flatMapLatest { query ->
            val account = query.account
            if (account == null) {
                flowOf(null)
            } else {
                val entries = when {
                    query.pickFor != null -> library.albumCandidates(account.id, query.pickFor)

                    query.album != null -> library.albumTimeline(account.id, query.album, query.photoOrder)

                    query.folder != null -> library.folderTimeline(account.id, query.folder)

                    query.tag != null -> library.tagTimeline(account.id, query.tag)

                    query.person != null -> library.personTimeline(account.id, query.person)

                    query.archive -> library.archive(account.id)

                    // A memory's photos, oldest first (ME-4).
                    query.memory != null -> memories.timeline(account.id, query.memory)

                    // A place's photos or those of an area of the map (MP-1, MP-2), from the index.
                    query.map is MapSelection.OfPlace -> library.placeTimeline(account.id, query.map.name)

                    query.map is MapSelection.OfArea -> library.areaTimeline(account.id, query.map.area)

                    query.map is MapSelection.OfCountry -> library.countryTimeline(account.id, query.map)

                    // A smart album's photos (SR-5), from the index.
                    query.smartAlbum != null -> flow {
                        val album = smartAlbums.album(account.id, query.smartAlbum)
                        if (album == null) emit(emptyList()) else emitAll(library.smartAlbumTimeline(account.id, album))
                    }

                    // A bar of Insights (SPEC §7.8), from the camera data of the index.
                    query.insights != null -> InsightsFilter.decode(query.insights)
                        ?.let { library.insightsTimeline(account.id, it) } ?: flowOf(emptyList())

                    // The device's photos that are not backed up yet stand among the server's (SPEC §7.18.7).
                    query.culling == CullingFilter.All -> combine(
                        partners.applyTo(account.id, library.timeline(account.id, query.filter, query.stack)),
                        device.library(account.id),
                    ) { server, device ->
                        DeviceTimeline.merge(server, device, query.filter, ZoneId.systemDefault())
                    }

                    // Rated or flagged as chosen (SPEC §7.8): the server's photos only, as their marks are there.
                    else -> combine(
                        partners.applyTo(account.id, library.timeline(account.id, query.filter, query.stack)),
                        culling.marks(account.id),
                    ) { server, marks ->
                        server.filter { query.culling.matches(marks[it.fileId] ?: CullingMark.NONE) }
                    }
                }
                entries.map { entries ->
                    val zone = ZoneId.systemDefault()
                    Timeline(
                        account = account.id,
                        items = TimelineSections.flatten(TimelineSections.group(entries, query.grouping, zone)),
                        summary = LibrarySummary(entries, zone),
                    )
                }
            }
        }
        .flowOn(Dispatchers.Default)

    private val syncStatus = combine(account, albumId, folderSource, tagId, personId) {
            account,
            album,
            folder,
            tag,
            person,
        ->
        ContentSource(account, album, folder, tag, person)
    }
        .flatMapLatest { source ->
            val account = source.account
            val album = source.album
            val folder = source.folder
            val tag = source.tag
            val person = source.person
            when {
                account == null -> flowOf(SyncStatus())

                person != null -> combine(personContent.status, people.contentFetched(account.id, person)) {
                        status,
                        fetched,
                    ->
                    // A person opened before counts as loaded, also offline.
                    status.copy(lastSuccess = status.lastSuccess ?: if (fetched) 0L else null)
                }

                tag != null -> combine(tagContent.status, tags.contentFetched(account.id, tag)) { status, fetched ->
                    // A tag opened before counts as loaded, also offline.
                    status.copy(lastSuccess = status.lastSuccess ?: if (fetched) 0L else null)
                }

                folder != null -> combine(
                    folderContent.status,
                    folders.folder(account.id, folder.view, folder.path).map { it?.contentFetched == true },
                ) { status, fetched ->
                    // A folder read before counts as loaded, also offline.
                    status.copy(lastSuccess = status.lastSuccess ?: if (fetched) 0L else null)
                }

                album == null -> sync.status(account.id)

                else -> combine(albumStatus, albums.contentFetched(account.id, album)) { status, fetched ->
                    // An album read before counts as loaded, also offline.
                    status.copy(lastSuccess = status.lastSuccess ?: if (fetched) 0L else null)
                }
            }
        }

    private val album = combine(account, albumId, pickerAlbum) { account, album, picker ->
        account to (album ?: picker)
    }
        .flatMapLatest { (account, album) ->
            if (account == null || album == null) flowOf(null) else albums.album(account.id, album)
        }

    private val memory = combine(account, memoryId) { account, id -> account to id }
        .flatMapLatest { (account, id) ->
            if (account == null || id == null) flowOf(null) else memories.memory(account.id, id)
        }

    private val folder = combine(account, folderSource) { account, source -> account to source }
        .flatMapLatest { (account, source) ->
            if (account == null ||
                source == null
            ) {
                flowOf(null)
            } else {
                folders.folder(account.id, source.view, source.path)
            }
        }

    private val tag = combine(account, tagId) { account, id -> account to id }
        .flatMapLatest { (account, id) ->
            if (account == null || id == null) flowOf(null) else tags.tag(account.id, id)
        }

    /** Whether this picks for an album, and how many shared photos it leaves out (AL-4). */
    private val picking = combine(account, pickerAlbum) { account, picker -> account.takeIf { picker != null } }
        .flatMapLatest { account ->
            if (account == null) flowOf(false to 0) else library.sharedCount(account.id).map { true to it }
        }

    private val presets = account.flatMapLatest { account ->
        if (account == null) flowOf(emptyList()) else lookBatch.presets(account.id)
    }

    val state: StateFlow<LibraryUiState> = combine(account, filter, columns, items, syncStatus) {
            account,
            filter,
            columns,
            timeline,
            status,
        ->
        // Right after switching accounts the previous account's timeline may still be the latest one.
        val timeline = timeline?.takeIf { it.account == account?.id }
        // The index is on screen: the syncs of app start may write to it now (they held back the first read).
        if (timeline != null) launchGate.open()
        LibraryUiState(
            account = account,
            filter = filter,
            columns = columns,
            items = timeline?.items.orEmpty(),
            loaded = timeline != null,
            sync = status,
            summary = timeline?.summary ?: LibrarySummary.EMPTY,
        )
    }.combine(zoom) { state, zoom ->
        state.copy(zoom = zoom)
    }.combine(online) { state, online ->
        state.copy(online = online)
    }.combine(selection) { state, selection ->
        state.copy(selection = selection)
    }.combine(deleted) { state, deleted ->
        state.copy(deleted = deleted)
    }.combine(album) { state, album ->
        state.copy(album = album)
    }.combine(picking) { state, (picking, shared) ->
        state.copy(picking = picking, sharedLeftOut = shared)
    }.combine(folderSource) { state, source ->
        state.copy(folderSource = source)
    }.combine(folder) { state, folder ->
        state.copy(folder = folder)
    }.combine(combine(archive, archived, ::Pair)) { state, (archive, archived) ->
        state.copy(archive = archive, archived = archived)
    }.combine(combine(pasted, looks.clipboard, ::Pair)) { state, (pasted, look) ->
        state.copy(pasted = pasted, canPasteEdits = look != null)
    }.combine(combine(presets, lookProgress, lookResult, ::Triple)) { state, (presets, progress, result) ->
        state.copy(presets = presets, lookProgress = progress, lookResult = result)
    }.combine(memoryId.combine(memory, ::Pair)) { state, (id, memory) ->
        state.copy(memoryId = id, memory = memory)
    }.combine(combine(tagId, tag, ::Pair)) { state, (tagId, tag) ->
        state.copy(tagId = tagId, tag = tag)
    }.combine(mapSelection) { state, map ->
        state.copy(mapSelection = map)
    }.combine(personId) { state, person ->
        state.copy(personId = person)
    }.combine(smartAlbumId) { state, smart ->
        state.copy(smartAlbumId = smart)
    }.combine(insights) { state, insights ->
        state.copy(insights = insights)
    }.combine(combine(cullingFilter, rejected, ::Pair)) { state, (culling, rejected) ->
        state.copy(culling = culling, rejected = rejected)
    }.combine(partnerPhotos) { state, partnerPhotos ->
        state.copy(partnerPhotos = partnerPhotos)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), LibraryUiState())

    /** Tiles on screen whose header is read: video duration badge, motion photos (SPEC §6.4). */
    val tileProbes = TileProbes(viewModelScope) { ids -> account.first()?.let { probes.probe(it, ids) } }

    init {
        // Once stored, the choice is the stored level; later changes from another screen then show here too.
        viewModelScope.launch { storedZoom.collect { if (it == chosenZoom.value) chosenZoom.value = null } }
        // Sync at launch and when the account changes (iOS §5.4.4); at app start once the index shows (LaunchSyncGate).
        viewModelScope.launch {
            account.filterNotNull().distinctUntilChangedBy { it.id }.collect { sync.sync(it, SyncReason.LAUNCH) }
        }
        // Back online: sync again, so that the offline banner and a failed first sync go away by themselves.
        viewModelScope.launch {
            var wasOnline = true
            online.collect { isOnline ->
                if (isOnline && !wasOnline) account.first()?.let { sync.sync(it, SyncReason.LAUNCH) }
                wasOnline = isOnline
            }
        }
    }

    /** Shows the album [id] instead of the timeline (AL-2) and reads its content from the server. */
    fun setAlbum(id: Long) {
        if (albumId.value == id) return
        savedState[KEY_ALBUM] = id
        albumId.value = id
        albumContent.refresh(id)
    }

    /** Shows the photos of a folder (FS-1, FS-2) instead of the timeline and reads it from the server. */
    fun setFolder(view: FolderView, path: String) {
        val source = FolderSource(view, FolderPaths.normalize(path))
        if (folderSource.value == source) return
        savedState[KEY_FOLDER_VIEW] = view.name
        savedState[KEY_FOLDER_PATH] = source.path
        folderSource.value = source
        folderContent.refresh(source)
    }

    /** Shows the photos of the tag [id] instead of the timeline (TG-3) and reads them from the server. */
    fun setTag(id: Long) {
        if (tagId.value == id) return
        savedState[KEY_TAG] = id
        tagId.value = id
        tagContent.refresh(id)
    }

    /** Shows the photos of the person [id] instead of the timeline (PE-3) and reads them from the server. */
    fun setPerson(id: Long) {
        if (personId.value == id) return
        savedState[KEY_PERSON] = id
        personId.value = id
        personContent.refresh(id)
    }

    /** Shows the archived photos instead of the timeline (SPEC §7.13). */
    fun setArchive() {
        if (archive.value) return
        savedState[KEY_ARCHIVE] = true
        archive.value = true
    }

    /** Shows the photos of the smart album [id] instead of the timeline (SR-5). */
    fun setSmartAlbum(id: String) {
        if (smartAlbumId.value == id) return
        savedState[KEY_SMART] = id
        smartAlbumId.value = id
    }

    /** Shows the photos of a bar of Insights instead of the timeline (SPEC §7.8), as `InsightsFilter.encode`. */
    fun setInsights(filter: String) {
        if (insights.value == filter) return
        savedState[KEY_INSIGHTS] = filter
        insights.value = filter
    }

    /** Shows the photos of a place or of an area of the map instead of the timeline (MP-1, MP-2). */
    fun setMapSelection(selection: MapSelection) {
        if (mapSelection.value == selection) return
        savedState[KEY_MAP] = selection.encode()
        mapSelection.value = selection
    }

    /** Shows the photos of the memory [id] instead of the timeline (ME-4). */
    fun setMemory(id: String) {
        if (memoryId.value == id) return
        savedState[KEY_MEMORY] = id
        memoryId.value = id
    }

    /** Shows the library's photos that can be added to the album [id] (AL-4), for picking. */
    fun setPicker(id: Long) {
        if (pickerAlbum.value == id) return
        savedState[KEY_PICKER] = id
        pickerAlbum.value = id
    }

    fun setFilter(value: TimelineFilter) {
        savedState[KEY_FILTER] = value
        filter.value = value
    }

    /** "Hide partner photos" in the filter menu (SH-8): the account's setting, also in Settings › Partner sharing. */
    fun setPartnerPhotosShown(shown: Boolean) {
        viewModelScope.launch { account.first()?.let { partners.setShownInLibrary(it.id, shown) } }
    }

    /** Shows only the photos rated or flagged as [value] (SPEC §7.8); [CullingFilter.All] shows all again. */
    fun setCullingFilter(value: CullingFilter) {
        savedState[KEY_CULLING] = LibraryCulling.encode(value)
        cullingFilter.value = value
    }

    /**
     * "Delete rejected…" (SPEC §7.8, as iOS): every rejected photo of the library that the user may delete, after a
     * confirmation; "No rejected photos" when there is none. Pick wins over Rejected, as in the filter.
     */
    fun requestDeleteRejected() {
        val account = state.value.account ?: return
        viewModelScope.launch {
            val marks = culling.marks(account.id).first()
            val ids = marks.filter { (_, mark) -> CullingFilter.Rejected.matches(mark) }.keys.toList()
            val deletable = library.items(account.id, ids)
                .filter { it.isInOwnFiles && it.permissions?.contains(DELETE_PERMISSION) != false }
                .map { it.fileId }
            rejected.value = if (deletable.isEmpty()) RejectedPrompt.NoneRejected else RejectedPrompt.Confirm(deletable)
        }
    }

    /** Moves the rejected photos asked about to the server's trash, with Undo. */
    fun confirmDeleteRejected() {
        val account = state.value.account ?: return
        val prompt = rejected.value as? RejectedPrompt.Confirm
        rejected.value = null
        if (prompt == null) return
        viewModelScope.launch {
            val pending = outbox.delete(account.id, prompt.fileIds)
            deleted.value = DeletedNotice(prompt.fileIds.size, pending)
        }
    }

    fun dismissDeleteRejected() {
        rejected.value = null
    }

    fun setColumns(value: Int) {
        savedState[KEY_COLUMNS] = value
        columns.value = value
    }

    /** Shows another zoom level and remembers it on the device (SPEC §6.4). */
    fun setZoom(level: LibraryZoomLevel) {
        chosenZoom.value = level
        viewModelScope.launch { settings.setLibraryZoomLevel(level) }
    }

    fun setSelection(ids: Set<Long>) {
        selection.value = ids
    }

    /**
     * The selected server photos. Reads the selection itself, so that a selection just set (a key, a menu) counts.
     * Device photos (SPEC §7.18.7) have no server file: the server's actions leave them out.
     */
    private fun selectedPhotos(): List<GridItem.Photo> = state.value.items.filterIsInstance<GridItem.Photo>()
        .filter { it.entry.fileId in selection.value && !it.entry.isOnDevice }

    /** The selected device photos' MediaStore ids (SPEC §7.18.7). */
    fun selectedDevicePhotos(): List<Long> = selection.value.mapNotNull(DeviceMediaIds::mediaStoreId)

    /** "Back up now" on the selected device photos (SPEC §7.18.7): they go first in a run that starts now. */
    fun backUpSelection() {
        val ids = selectedDevicePhotos()
        val account = state.value.account ?: return
        setSelection(emptySet())
        if (ids.isNotEmpty()) viewModelScope.launch { backup.backUp(account.id, ids) }
    }

    /** "Back up now" on one device photo. */
    fun backUp(fileId: Long) {
        val id = DeviceMediaIds.mediaStoreId(fileId) ?: return
        val account = state.value.account ?: return
        viewModelScope.launch { backup.backUp(account.id, listOf(id)) }
    }

    /** Favourite the selection; if all are favourites already, remove them from favourites. */
    fun toggleFavoriteSelection() {
        val current = state.value
        val account = current.account ?: return
        // Others' photos in a shared album are theirs to favourite (SH-3).
        val selected = selectedPhotos().filter { it.entry.isInOwnFiles }
        val favorite = !selected.all { it.entry.favorite }
        // Actions on a stack apply to all its copies (TL-6).
        viewModelScope.launch { outbox.setFavorite(account.id, selected.flatMap { it.entry.allFileIds }, favorite) }
        setSelection(emptySet())
    }

    /** The selected files, stacks with all their copies (TL-6). */
    fun selectedFileIds(): List<Long> = selectedPhotos().flatMap { it.entry.allFileIds }

    /** How many files a delete of the selection removes; more than selected when stacks are selected (TL-6). */
    fun selectionFileCount(): Int = selectedPhotos().sumOf { it.entry.allFileIds.size }

    /** Moves the selection to the server's trash, with Undo (SPEC §2 Deleting); never others' photos (SH-3). */
    fun deleteSelection() {
        val current = state.value
        val account = current.account ?: return
        val ids = selectedPhotos().filter { it.entry.isInOwnFiles }.flatMap { it.entry.allFileIds }
        setSelection(emptySet())
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val pending = outbox.delete(account.id, ids)
            deleted.value = DeletedNotice(ids.size, pending)
        }
    }

    /** Takes the selection out of the album (not off the server), with Undo (AL-5). */
    fun removeSelectionFromAlbum() {
        val current = state.value
        val account = current.account ?: return
        val album = albumId.value ?: return
        val ids = selectedPhotos().map { it.entry.fileId }
        setSelection(emptySet())
        viewModelScope.launch {
            val pending = albums.remove(account.id, album, ids)
            if (pending.operationIds.isNotEmpty()) {
                deleted.value = DeletedNotice(pending.operationIds.size, pending, fromAlbum = true)
            }
        }
    }

    /** Takes the open tag from the selected photos (TG-2), through the outbox; others' photos keep it. */
    fun removeSelectionFromTag() {
        val account = state.value.account ?: return
        val tag = state.value.tag ?: return
        val ids = selectedPhotos().filter { it.entry.isInOwnFiles }.flatMap { it.entry.allFileIds }
        setSelection(emptySet())
        if (ids.isNotEmpty()) viewModelScope.launch { tags.setTag(account.id, ids, tag, assign = false) }
    }

    /**
     * Archives the selection (in the archive: unarchives it), with Undo (SPEC §7.13); stacks with all their copies
     * (TL-6), never others' photos (SH-3).
     */
    fun archiveSelection() {
        val current = state.value
        val account = current.account ?: return
        val ids = selectedPhotos().filter { it.entry.isInOwnFiles }.flatMap { it.entry.allFileIds }
        setSelection(emptySet())
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val pending = archives.archive(account, ids, archive = !current.archive)
            if (pending.count > 0) archived.value = ArchivedNotice(pending)
        }
    }

    /** Copy Edits on one edited photo (as iOS's grid menu): its look, for Paste Edits on others. */
    fun canCopyEdits(fileId: Long): Boolean {
        val account = state.value.account ?: return false
        return looks.canCopy(account.id, fileId)
    }

    fun copyEdits(fileId: Long) {
        val account = state.value.account ?: return
        looks.copy(account.id, fileId)
        setSelection(emptySet())
    }

    /**
     * Paste Edits on the selection (SPEC §7.16, as iOS `applyLook`): every photo gets the copied look and keeps its
     * crop, turns and removed objects; stacks with all their copies, videos left out; with Undo.
     */
    fun pasteEditsOnSelection() {
        looks.clipboard.value?.let(::applyLook)
    }

    /** Apply Preset ▸ on the selection (SPEC §7.16, as iOS's grid menu): the preset's look, as Paste Edits. */
    fun applyPresetOnSelection(preset: EditPreset) {
        applyLook(preset.recipe)
    }

    /**
     * Gives the selection's photos [look]; with "Apply Edits to the File" on, the files it can be written into get it
     * written, with progress and Cancel (as iOS `PhotoTaskModel.applyLook`).
     */
    private fun applyLook(look: EditRecipe) {
        val account = state.value.account ?: return
        if (lookJob?.isActive == true) return
        val ids = selectedPhotos().filter { it.entry.kind == MediaKind.IMAGE }.flatMap { it.entry.allFileIds }
        setSelection(emptySet())
        if (ids.isEmpty()) return
        lookJob = viewModelScope.launch {
            try {
                val result = lookBatch.apply(account, library.items(account.id, ids), look) { done, total ->
                    lookProgress.value = LookProgress(done, total)
                }
                when {
                    result.written > 0 || result.failed > 0 -> lookResult.value = result
                    result.pasted.count > 0 -> pasted.value = result.pasted
                }
            } finally {
                lookProgress.value = null
            }
        }
    }

    /** Stops writing a look into files; the files written so far keep it. */
    fun cancelLook() {
        lookJob?.cancel()
    }

    /** Undo of a look that also wrote files: the photos that got it as a recipe get their edit back. */
    fun undoLook() {
        val result = lookResult.value ?: return
        val account = state.value.account ?: return
        lookResult.value = null
        if (result.pasted.count > 0) viewModelScope.launch { looks.undo(account, result.pasted) }
    }

    fun dismissLookResult() {
        lookResult.value = null
    }

    fun undoPaste() {
        val notice = pasted.value ?: return
        val account = state.value.account ?: return
        pasted.value = null
        viewModelScope.launch { looks.undo(account, notice) }
    }

    fun dismissPasted() {
        pasted.value = null
    }

    fun undoArchive() {
        val notice = archived.value ?: return
        val account = state.value.account ?: return
        archived.value = null
        viewModelScope.launch { archives.undo(account, notice.pending) }
    }

    fun dismissArchived() {
        archived.value = null
    }

    fun undoDelete() {
        val notice = deleted.value ?: return
        deleted.value = null
        viewModelScope.launch { outbox.undo(notice.pending) }
    }

    fun dismissDeleted() {
        deleted.value = null
    }

    fun refresh() {
        val album = albumId.value
        val folder = folderSource.value
        val tag = tagId.value
        val person = personId.value
        when {
            album != null -> albumContent.refresh(album)

            folder != null -> folderContent.refresh(folder)

            tag != null -> tagContent.refresh(tag)

            person != null -> personContent.refresh(person)

            else -> state.value.account?.let { current ->
                viewModelScope.launch { sync.sync(current, SyncReason.PULL_TO_REFRESH) }
            }
        }
    }

    private class Timeline(val account: AccountId, val items: List<GridItem>, val summary: LibrarySummary)

    private data class Query(
        val account: Account?,
        val filter: TimelineFilter,
        val grouping: Grouping,
        val stack: Boolean,
        val album: Long?,
        val photoOrder: AlbumPhotosSortOrder = AlbumPhotosSortOrder.DEFAULT,
        val pickFor: Long? = null,
        val folder: String? = null,
        val archive: Boolean = false,
        val memory: String? = null,
        val tag: Long? = null,
        val map: MapSelection? = null,
        val person: Long? = null,
        val smartAlbum: String? = null,
        val insights: String? = null,
        val culling: CullingFilter = CullingFilter.All,
    )

    private data class ContentSource(
        val account: Account?,
        val album: Long?,
        val folder: FolderSource?,
        val tag: Long?,
        val person: Long?,
    )

    private companion object {
        const val KEY_FILTER = "filter"
        const val KEY_CULLING = "culling"
        const val DELETE_PERMISSION = 'D'
        const val KEY_COLUMNS = "columns"
        const val KEY_ALBUM = "album"
        const val KEY_PICKER = "picker"
        const val KEY_FOLDER_VIEW = "folderView"
        const val KEY_FOLDER_PATH = "folderPath"
        const val KEY_ARCHIVE = "archive"
        const val KEY_MEMORY = "memory"
        const val KEY_TAG = "tag"
        const val KEY_MAP = "map"
        const val KEY_PERSON = "person"
        const val KEY_SMART = "smartAlbum"
        const val KEY_INSIGHTS = "insights"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
