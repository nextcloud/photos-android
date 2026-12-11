/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.family

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.sqlite.db.SimpleSQLiteQuery
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.data.library.SyncReason
import com.nextcloud.photos.core.data.library.TimelineFolders
import com.nextcloud.photos.core.data.library.toEntity
import com.nextcloud.photos.core.data.library.toMediaItem
import com.nextcloud.photos.core.data.people.PeopleRepository
import com.nextcloud.photos.core.database.library.FamilyDecisionEntity
import com.nextcloud.photos.core.domain.family.FamilyCandidate
import com.nextcloud.photos.core.domain.family.FamilyFileNames
import com.nextcloud.photos.core.domain.family.FamilyFolderMoment
import com.nextcloud.photos.core.domain.family.FamilySuggestion
import com.nextcloud.photos.core.domain.family.FamilySuggestions
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.ArchivePaths
import com.nextcloud.photos.core.model.FamilyDecision
import com.nextcloud.photos.core.model.FamilyLibrarySettings
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaPaths
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.SharedFolder
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.FileOperations
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.family.SharedFolderService
import com.nextcloud.photos.core.network.index.IndexQuery
import com.nextcloud.photos.core.network.index.PhotoIndexService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Move or copy into the family folder. */
enum class FamilyAction { MOVE, COPY }

/** The suggestions of one account and what runs (as iOS `FamilyLibraryModel`). */
data class FamilyState(
    val suggestions: List<FamilySuggestion> = emptyList(),
    val loading: Boolean = false,
    /** The last look for suggestions failed (the server could not be reached, …). */
    val failed: Boolean = false,
    /** Photos done of a move or copy that runs, and how many there are. */
    val progress: Pair<Int, Int>? = null,
)

private val Context.familyStore: DataStore<Preferences> by preferencesDataStore(name = "family_library")

/**
 * The family library (SPEC §8, as iOS §16.7.2): suggests the user's own photos that belong in a shared family folder,
 * and moves or copies them there when the user says so. Never anything without the user's confirmation; what was
 * moved, copied or dismissed is not suggested again (the `family_decision` table). The options and decisions are per
 * account and on this device, as iOS's §16.7.2 says.
 */
@Singleton
@Suppress("LongParameterList", "TooManyFunctions") // the folder, its photos, the index, people and the moves
class FamilyLibrary internal constructor(
    private val store: DataStore<Preferences>,
    private val databases: LibraryDatabases,
    private val credentials: AccountCredentialsProvider,
    private val folders: SharedFolderService,
    private val index: PhotoIndexService,
    private val files: FileOperations,
    private val features: ServerFeaturesRepository,
    private val people: PeopleRepository,
    private val sync: LibrarySync,
    private val timelineFolders: TimelineFolders?,
    private val clock: Clock,
) {
    @Inject
    @Suppress("LongParameterList")
    constructor(
        @ApplicationContext context: Context,
        databases: LibraryDatabases,
        credentials: AccountCredentialsProvider,
        folders: SharedFolderService,
        index: PhotoIndexService,
        files: FileOperations,
        features: ServerFeaturesRepository,
        people: PeopleRepository,
        sync: LibrarySync,
        timelineFolders: TimelineFolders,
        clock: Clock,
    ) : this(
        context.familyStore, databases, credentials, folders, index, files, features, people, sync, timelineFolders,
        clock,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val states = ConcurrentHashMap<AccountId, MutableStateFlow<FamilyState>>()
    private val refreshedAt = ConcurrentHashMap<AccountId, Long>()
    private val locks = ConcurrentHashMap<AccountId, Mutex>()

    private fun key(account: AccountId) = stringPreferencesKey("settings-${account.value}")

    private fun mutableState(account: AccountId) = states.getOrPut(account) { MutableStateFlow(FamilyState()) }

    fun settings(account: AccountId): Flow<FamilyLibrarySettings> = store.data.map { preferences ->
        preferences[key(account)]?.let { runCatching { json.decodeFromString<FamilyLibrarySettings>(it) }.getOrNull() }
            ?: FamilyLibrarySettings()
    }.distinctUntilChanged()

    fun state(account: AccountId): StateFlow<FamilyState> = mutableState(account).asStateFlow()

    /** How many photos were dismissed ("Suggest Dismissed Photos Again" shows while there are some). */
    fun dismissedCount(account: AccountId): Flow<Int> =
        databases.get(account).familyDao().observeCount(FamilyDecision.DISMISSED.raw)

    /** The named people the user can pick as family, most photos first (as iOS `namedPeople`). */
    fun namedPeople(account: AccountId): Flow<List<Person>> =
        people.people(account).map { list -> list.filter { !it.unnamed && it.count != 0 } }

    /** Folders the family library can use. */
    suspend fun sharedFolders(account: Account): List<SharedFolder> =
        folders.writableSharedFolders(credentials.credentials(account))

    /**
     * Stores new options. Another folder starts over: what was decided for the old one does not hold for the new one.
     * The suggestions are looked for again.
     */
    suspend fun update(account: Account, change: (FamilyLibrarySettings) -> FamilyLibrarySettings) {
        val current = settings(account.id).first()
        val updated = change(current)
        if (updated == current) return
        if (updated.folder?.path != current.folder?.path) databases.get(account.id).familyDao().forgetAll()
        store.edit { it[key(account.id)] = json.encodeToString(FamilyLibrarySettings.serializer(), updated) }
        mutableState(account.id).update { it.copy(suggestions = emptyList(), failed = false) }
        refreshedAt.remove(account.id)
        refresh(account, force = true)
    }

    /** Turns the family library off; the folder and its photos stay as they are. */
    suspend fun turnOff(account: Account) = update(account) { FamilyLibrarySettings() }

    /** Lets dismissed photos be suggested again (all decisions are forgotten, as iOS). */
    suspend fun showDismissedAgain(account: Account) {
        databases.get(account.id).familyDao().forgetAll()
        refresh(account, force = true)
    }

    /** Whether photos in [path] show in the Library (one of the timeline folders or below one). */
    fun inLibrary(account: AccountId, path: String): Flow<Boolean> = features.observe(account).map { features ->
        (features?.photos ?: PhotosConfig()).sourceFolders.any { folder ->
            folder == "/" || path == folder || path.startsWith(folder.trimEnd('/') + "/")
        }
    }.distinctUntilChanged()

    /** "Show Family Folder in Library": adds the folder to the timeline folders (re-indexes). */
    suspend fun showInLibrary(account: Account, path: String) {
        val folders = timelineFolders(account)
        if (path !in folders) timelineFolders?.set(account, folders + path)
    }

    private suspend fun timelineFolders(account: Account) =
        (features.observeCurrent(account)?.photos ?: PhotosConfig()).sourceFolders

    /** Looks for the suggestions again (at most every 30 minutes unless [force]). */
    suspend fun refresh(account: Account, force: Boolean = false) {
        val state = mutableState(account.id)
        val settings = settings(account.id).first()
        val folder = settings.folder
        if (folder == null) {
            state.update { FamilyState() }
            return
        }
        val now = clock.instant().epochSecond
        val last = refreshedAt[account.id]
        if (!force && last != null && now - last < REFRESH_INTERVAL_SECONDS) return
        val lock = locks.getOrPut(account.id) { Mutex() }
        if (lock.isLocked) return
        lock.withLock {
            refreshedAt[account.id] = now
            state.update { it.copy(loading = true) }
            try {
                val suggestions = suggestions(account, settings, folder.path)
                state.update { it.copy(suggestions = suggestions, loading = false, failed = false) }
            } catch (e: NetworkException) {
                PhotosLog.w(TAG, "Family suggestions failed", e)
                state.update { it.copy(loading = false, failed = true) }
            }
        }
    }

    private suspend fun suggestions(
        account: Account,
        settings: FamilyLibrarySettings,
        folder: String,
    ): List<FamilySuggestion> {
        val zone = ZoneId.systemDefault()
        val credentials = credentials.credentials(account)
        // What the family folder has: its newest thousand photos tell the days and places the family shared.
        val moments = folderMoments(account, credentials, folder)
        val days = moments.map { FamilySuggestions.day(it.captureTime, zone) }.toSortedSet()
        refreshMembers(account, settings.members)
        val candidates = candidates(account.id, settings.members, days, folder, zone)
        val decided = databases.get(account.id).familyDao().decidedFileIds().toSet()
        return FamilySuggestions.suggestions(candidates, settings.members.toSet(), moments, decided, zone)
    }

    private suspend fun folderMoments(account: Account, credentials: ClientCredentials, folder: String) =
        (features.observeCurrent(account)?.photos ?: PhotosConfig()).let { config ->
            index.page(
                credentials,
                folder,
                config.imageMimes + config.videoMimes,
                IndexQuery.All,
                null,
                FOLDER_PHOTOS,
            ).items
                .map { it.toEntity(folder, 0).toMediaItem() }
                .filter { !it.isLivePhotoVideo }
                .map(FamilyFolderMoment::of)
        }

    /** The members' photos are read when they were not yet (people's photos are read when a person opens). */
    private suspend fun refreshMembers(account: Account, members: List<String>) {
        if (members.isEmpty()) return
        val ids = databases.get(account.id).familyDao().personIds(members)
        ids.forEach { id ->
            runCatching { people.refreshContent(account, id) }
                .onFailure { PhotosLog.w(TAG, "Family member's photos not read", it) }
        }
    }

    /**
     * The user's own photos and videos that could be suggested (as iOS `FamilyStore.candidates`): in the user's own
     * storage, outside the family folder and the archive, no Live Photo motion parts; only those with one of
     * [members] in them or taken on one of [days]. Each comes with the named people in it.
     */
    internal suspend fun candidates(
        account: AccountId,
        members: List<String>,
        days: Collection<LocalDate>,
        folder: String,
        zone: ZoneId,
    ): List<FamilyCandidate> {
        if (members.isEmpty() && days.isEmpty()) return emptyList()
        val dao = databases.get(account).familyDao()
        val items = LinkedHashMap<Long, MediaItem>()
        val ranges = days.map { day ->
            day.atStartOfDay(zone).toEpochSecond() to day.plusDays(1).atStartOfDay(zone).toEpochSecond()
        }
        val groups: List<List<Pair<Long, Long>>?> = if (ranges.isEmpty()) {
            listOf(
                null,
            )
        } else {
            ranges.chunked(DAYS_PER_QUERY)
        }
        groups.forEachIndexed { index, chunk ->
            // The members' photos once, with the first chunk of days.
            val withMembers = index == 0 && members.isNotEmpty()
            if (chunk == null && !withMembers) return@forEachIndexed
            val args = mutableListOf<Any>(ArchivePaths.ROOT, MediaPaths.DAV_ROOT, folder.trimEnd('/') + "/")
            val matches = mutableListOf<String>()
            if (withMembers) {
                matches +=
                    "media.file_id IN (SELECT i.file_id FROM person_item i JOIN person p ON p.id = i.person_id " +
                    "WHERE p.name IN (${members.joinToString(",") { "?" }}))"
                args.addAll(members)
            }
            chunk?.forEach { (start, end) ->
                matches += "(media.capture_time >= ? AND media.capture_time < ?)"
                args.add(start)
                args.add(end)
            }
            if (matches.isEmpty()) return@forEachIndexed
            val sql = "SELECT media.* FROM media WHERE media.source_root != ? AND instr(media.path, ?) != 1 " +
                "AND instr(media.path, ?) != 1 AND (media.mount_type IS NULL OR media.mount_type = '') " +
                "AND media.is_live_photo_video = 0 AND (${matches.joinToString(" OR ")})"
            dao.media(SimpleSQLiteQuery(sql, args.toTypedArray())).forEach { items[it.fileId] = it.toMediaItem() }
        }
        val names = HashMap<Long, MutableSet<String>>()
        items.keys.chunked(IDS_PER_QUERY).forEach { chunk ->
            dao.people(chunk).forEach { names.getOrPut(it.fileId) { mutableSetOf() }.add(it.name) }
        }
        return items.values.map { FamilyCandidate(it, names[it.fileId].orEmpty()) }
    }

    /** The photos of a suggestion, newest first (those still in the library). */
    suspend fun items(account: AccountId, suggestion: FamilySuggestion): List<MediaItem> {
        val rows = databases.get(account).mediaDao().getAll(suggestion.fileIds).associateBy { it.fileId }
        return suggestion.fileIds.mapNotNull { rows[it]?.toMediaItem() }
    }

    /** Never suggests these photos again. */
    suspend fun dismiss(account: AccountId, fileIds: List<Long>) {
        record(account, FamilyDecision.DISMISSED, fileIds)
        remove(account, fileIds)
    }

    /**
     * Moves or copies photos into the family folder (their Live Photo motion parts along, under the photo's new name).
     * A name that is taken in the folder gets " 2", " 3"…; a sync follows. Returns how many failed.
     */
    suspend fun apply(account: Account, action: FamilyAction, items: List<MediaItem>): Int {
        val folder = settings(account.id).first().folder ?: return items.size
        val state = mutableState(account.id)
        if (state.value.progress != null) return items.size
        state.update { it.copy(progress = 0 to items.size) }
        val credentials = credentials.credentials(account)
        val videos = livePhotoVideos(account.id, items)
        val done = mutableListOf<Long>()
        var failed = 0
        try {
            for (item in items) {
                if (add(credentials, item, videos[item.fileId], folder.path, action)) done += item.fileId else failed++
                state.update { it.copy(progress = done.size + failed to items.size) }
            }
            record(account.id, if (action == FamilyAction.MOVE) FamilyDecision.MOVED else FamilyDecision.COPIED, done)
            remove(account.id, done)
        } finally {
            state.update { it.copy(progress = null) }
        }
        if (done.isNotEmpty()) sync.sync(account, SyncReason.SYNC_NOW)
        return failed
    }

    /** Moves or copies [item] and its Live Photo motion part [video] into [folder]; false when it failed. */
    private suspend fun add(
        credentials: ClientCredentials,
        item: MediaItem,
        video: MediaItem?,
        folder: String,
        action: FamilyAction,
    ): Boolean = try {
        val target = transfer(credentials, item.path, item.name, folder, action)
        if (video != null) {
            // The motion part keeps the photo's new name, with its own extension.
            val name = FamilyFileNames.motionName(target, video.name)
            runCatching { transfer(credentials, video.path, name, folder, action) }
                .onFailure { PhotosLog.w(TAG, "Motion part not added to the family folder", it) }
        }
        true
    } catch (e: NetworkException) {
        PhotosLog.w(TAG, "Family ${action.name.lowercase()} failed", e)
        false
    }

    /** Moves or copies one file; a name that is taken in the folder gets a number. Returns the new path. */
    private suspend fun transfer(
        credentials: ClientCredentials,
        path: String,
        name: String,
        folder: String,
        action: FamilyAction,
    ): String {
        var last: NetworkException? = null
        for (attempt in 1..FamilyFileNames.MAXIMUM_ATTEMPTS) {
            val target = FamilyFileNames.destination(folder, name, attempt)
            try {
                when (action) {
                    FamilyAction.MOVE -> files.move(credentials, path, target)
                    FamilyAction.COPY -> files.copy(credentials, path, target)
                }
                return target
            } catch (e: NetworkException) {
                // 412: a file of that name is there.
                if (e.httpStatus != HTTP_PRECONDITION_FAILED) throw e
                last = e
            }
        }
        throw last ?: NetworkException(NetworkFailure.OTHER, "No free name")
    }

    private suspend fun livePhotoVideos(account: AccountId, items: List<MediaItem>): Map<Long, MediaItem> {
        val peers = items.mapNotNull { item -> item.livePhotoPeer?.let { item.fileId to it } }
        if (peers.isEmpty()) return emptyMap()
        val videos = databases.get(account).mediaDao().getAll(peers.map { it.second })
            .map { it.toMediaItem() }.filter { it.isLivePhotoVideo }.associateBy { it.fileId }
        return peers.mapNotNull { (photo, peer) -> videos[peer]?.let { photo to it } }.toMap()
    }

    private suspend fun record(account: AccountId, decision: FamilyDecision, fileIds: List<Long>) {
        if (fileIds.isEmpty()) return
        val now = clock.instant().epochSecond
        databases.get(account).familyDao().record(fileIds.map { FamilyDecisionEntity(it, decision.raw, now) })
    }

    private fun remove(account: AccountId, fileIds: List<Long>) {
        val gone = fileIds.toSet()
        mutableState(account).update { state ->
            state.copy(
                suggestions = state.suggestions.mapNotNull { suggestion ->
                    suggestion.copy(
                        fileIds = suggestion.fileIds.filterNot {
                            it in gone
                        },
                    ).takeIf { it.fileIds.isNotEmpty() }
                },
            )
        }
    }

    private companion object {
        const val TAG = "FamilyLibrary"
        const val REFRESH_INTERVAL_SECONDS = 30 * 60L
        const val FOLDER_PHOTOS = 1000
        const val DAYS_PER_QUERY = 200
        const val IDS_PER_QUERY = 500
        const val HTTP_PRECONDITION_FAILED = 412
    }
}
