/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.albums

import androidx.room.withTransaction
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.outbox.AlbumFields
import com.nextcloud.photos.core.data.outbox.OutboxOperation
import com.nextcloud.photos.core.data.outbox.OutboxScheduler
import com.nextcloud.photos.core.data.outbox.PendingDelete
import com.nextcloud.photos.core.data.outbox.operation
import com.nextcloud.photos.core.data.outbox.outboxEntity
import com.nextcloud.photos.core.data.upload.ImportAlbums
import com.nextcloud.photos.core.data.upload.UploadedMedia
import com.nextcloud.photos.core.database.library.AlbumDao
import com.nextcloud.photos.core.database.library.AlbumEntity
import com.nextcloud.photos.core.database.library.AlbumItemEntity
import com.nextcloud.photos.core.database.library.AlbumRow
import com.nextcloud.photos.core.database.library.LibraryDatabase
import com.nextcloud.photos.core.domain.sharing.SharedAlbums
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.AlbumActivity
import com.nextcloud.photos.core.model.AlbumAddResult
import com.nextcloud.photos.core.model.AlbumCover
import com.nextcloud.photos.core.model.AlbumFilters
import com.nextcloud.photos.core.model.AlbumOwner
import com.nextcloud.photos.core.model.AlbumSharing
import com.nextcloud.photos.core.model.MediaPaths
import com.nextcloud.photos.core.network.AlbumService
import com.nextcloud.photos.core.network.RemoteAlbum
import com.nextcloud.photos.core.network.RemoteAlbumItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The user's own albums (SPEC §7.5 AL-1…AL-5) and the albums shared with the user (SH-3): read from the index,
 * refreshed from the server on request, changed through the outbox (SPEC §4.2), so everything works offline and shows
 * at once. In a shared album the user can add their own photos, remove those, and leave it.
 */
@Suppress("TooManyFunctions") // one function per album operation (AL-1…AL-5)
@Singleton
class AlbumRepository @Inject constructor(
    private val databases: LibraryDatabases,
    private val credentials: AccountCredentialsProvider,
    private val service: AlbumService,
    private val scheduler: OutboxScheduler,
    private val clock: Clock,
    private val covers: AlbumCoverStore,
) : ImportAlbums {
    private val refreshedAt = ConcurrentHashMap<AccountId, Long>()

    /** Counts album changes queued here, so a refresh knows when one happened while it read the listing. */
    private val albumChanges = AtomicLong()

    fun albums(account: AccountId): Flow<List<Album>> =
        databases.get(account).albumDao().observeAlbums().distinctUntilChanged().map { rows ->
            rows.map { it.toAlbum() }
        }

    fun album(account: AccountId, id: Long): Flow<Album?> = albums(account).map { list -> list.find { it.id == id } }

    /** Who the own album is shared with as last seen (SH-1, SH-2); null for an album that is not on the server. */
    fun sharing(account: AccountId, id: Long): Flow<AlbumSharing?> =
        databases.get(account).albumDao().observe(id).map { album ->
            album?.takeIf { it.remoteName != null && it.owner == null }
                ?.let { AlbumSharing(decodeCollaborators(it.collaborators)) }
        }.distinctUntilChanged()

    /** Remembers what the share sheet read or changed; the cards and the header show it, also offline. */
    suspend fun rememberSharing(account: AccountId, remoteName: String, sharing: AlbumSharing) =
        databases.get(account).albumDao().setCollaborators(remoteName, encodeCollaborators(sharing.collaborators))

    /** Whether the album's content was read from the server at least once (else an empty album may just be unread). */
    fun contentFetched(account: AccountId, id: Long): Flow<Boolean> =
        databases.get(account).albumDao().observe(id).map { it?.contentFetchedAt != null }.distinctUntilChanged()

    /**
     * Reads the album lists, own and shared with the user (two PROPFINDs, expensive on the server: call it when the
     * albums show; without [force] at most every [REFRESH_INTERVAL_MS], as iOS). Albums with queued changes keep them:
     * a pending create stays, a pending rename keeps its new name, a pending delete or leave stays hidden.
     */
    suspend fun refresh(account: Account, force: Boolean = true) {
        val last = refreshedAt[account.id]
        if (force || last == null || clock.millis() - last >= REFRESH_INTERVAL_MS) {
            val credentials = credentials.credentials(account)
            val db = databases.get(account.id)
            var attempt = 0
            while (true) {
                attempt++
                // The listing takes a while: an album change the outbox sends meanwhile may be missing from it.
                val pendingBefore = db.outboxDao().pendingAlbumIds().toSet()
                val changesBefore = albumChanges.get()
                val remote = service.albums(credentials)
                val shared = service.sharedAlbums(credentials)
                val current = db.withTransaction {
                    val stale = albumChanges.get() != changesBefore ||
                        !db.outboxDao().pendingAlbumIds().toSet().containsAll(pendingBefore)
                    if (!stale || attempt >= MAX_LISTING_ATTEMPTS) {
                        // What is new in shared albums (SH-9), from current listings only.
                        val before = if (!stale) AlbumActivityRecorder.before(db) else null
                        // A stale listing only updates the albums it has: it neither adds nor removes any.
                        merge(db, remote, current = !stale)
                        mergeShared(db, shared, current = !stale)
                        before?.let { AlbumActivityRecorder.record(db, it, remote, shared, clock.millis()) }
                    }
                    !stale
                }
                if (current || attempt >= MAX_LISTING_ATTEMPTS) break
            }
            refreshedAt[account.id] = clock.millis()
        }
        // The covers chosen on other devices (AL-7, read at most every 5 min); also puts the chosen covers on albums
        // new here, and sends choices made offline.
        covers.refresh(account, force)
    }

    /**
     * Writes a listing over the albums, keeping queued changes. A listing that is not [current] (an album change
     * reached the server while it was read) only updates albums: a just-created album would be missing from it and
     * a just-renamed one show under its old name.
     */
    private suspend fun merge(db: LibraryDatabase, remote: List<RemoteAlbum>, current: Boolean) = db.withTransaction {
        val dao = db.albumDao()
        val pending = db.outboxDao().pendingAlbumIds().toSet()
        val local = dao.all().filter { it.owner == null }
        val byRemoteName = local.filter { it.remoteName != null }.associateBy { it.remoteName }
        // An album created here whose create is queued: the server's album of that name becomes it then.
        val creating = local.filter { it.remoteName == null }.map { it.name }.toSet()
        remote.filterNot { it.name !in byRemoteName && it.name in creating }.forEach { album ->
            val existing = byRemoteName[album.name]
            // Queued changes (rename, location, description, cover) stay until the server has them.
            val queued = existing?.takeIf { it.id in pending }
            val updated = (existing ?: AlbumEntity(name = album.name, remoteName = album.name)).copy(
                name = queued?.name ?: album.name,
                location = queued?.location ?: album.location.orEmpty(),
                description = queued?.description ?: album.description.orEmpty(),
                serverCover = if (queued != null) queued.serverCover else album.coverFileId,
                itemCount = album.itemCount ?: 0,
                lastPhoto = album.lastPhotoFileId,
                dateStart = album.dateStart,
                dateEnd = album.dateEnd,
                lastModified = album.lastModified,
                collaborators = encodeCollaborators(album.collaborators),
                filters = album.filters.orEmpty(),
            )
            if (existing == null) {
                if (current) dao.insert(updated)
            } else if (updated != existing) {
                dao.update(updated)
            }
        }
        if (current) dropMissing(dao, local.filter { it.remoteName != null }, remote, pending)
    }

    /** Deletes the [local] albums the server's listing no longer has, except those with queued changes. */
    private suspend fun dropMissing(
        dao: AlbumDao,
        local: List<AlbumEntity>,
        remote: List<RemoteAlbum>,
        pending: Set<Long>,
    ) {
        val names = remote.map { it.name }.toSet()
        local.filter { it.remoteName !in names && it.id !in pending }.forEach { dao.delete(it.id) }
    }

    /**
     * Writes the listing of albums shared with the user over theirs (SH-3): the title without the owner's id, the
     * owner from the album's only collaborator. An album the user is leaving stays hidden until the server has it.
     */
    private suspend fun mergeShared(db: LibraryDatabase, remote: List<RemoteAlbum>, current: Boolean) =
        db.withTransaction {
            val dao = db.albumDao()
            val pending = db.outboxDao().pendingAlbumIds().toSet()
            val local = dao.all().filter { it.owner != null }
            val byRemoteName = local.associateBy { it.remoteName }
            remote.forEach { album ->
                val owner = album.collaborators.firstOrNull()
                val ownerId = owner?.id ?: album.name.substringAfterLast(" (").removeSuffix(")")
                val existing = byRemoteName[album.name]
                val updated = (existing ?: AlbumEntity(name = album.name, remoteName = album.name)).copy(
                    name = SharedAlbums.title(album.name, owner?.id),
                    location = album.location.orEmpty(),
                    description = album.description.orEmpty(),
                    serverCover = album.coverFileId,
                    itemCount = album.itemCount ?: 0,
                    lastPhoto = album.lastPhotoFileId,
                    dateStart = album.dateStart,
                    dateEnd = album.dateEnd,
                    lastModified = album.lastModified,
                    owner = ownerId,
                    ownerName = owner?.label?.ifEmpty { null } ?: ownerId,
                )
                if (existing == null) {
                    if (current) dao.insert(updated)
                } else if (updated != existing) {
                    dao.update(updated)
                }
            }
            if (current) dropMissing(dao, local, remote, pending)
        }

    /**
     * Reads the album's photos (one PROPFIND, the server does not page); queued changes are applied on top. In a
     * shared album others' photos are kept with their path in the album, so they show and open (SH-3).
     */
    suspend fun refreshContent(account: Account, albumId: Long) {
        val db = databases.get(account.id)
        val entity = db.albumDao().get(albumId) ?: return
        val name = entity.remoteName ?: return
        val shared = entity.owner != null
        val items = service.items(credentials.credentials(account), name, shared)
        val othersPath: ((RemoteAlbumItem) -> String)? = if (shared) {
            { item -> MediaPaths.sharedAlbumChild(account.userId, name, item.childName) }
        } else {
            null
        }
        db.withTransaction {
            val dao = db.albumDao()
            val album = dao.get(albumId) ?: return@withTransaction
            db.albumItemDao().deleteItems(albumId)
            db.albumItemDao().upsertItems(items.mapNotNull { it.toEntity(albumId, othersPath) })
            db.outboxDao().pendingForAlbum(albumId).map { it.operation() }.forEach { operation ->
                when (operation) {
                    is OutboxOperation.AddToAlbum -> db.albumItemDao().upsertItems(listOf(operation.item))

                    is OutboxOperation.RemoveFromAlbum -> db.albumItemDao().deleteItems(
                        albumId,
                        listOf(operation.item.fileId),
                    )

                    else -> Unit
                }
            }
            // Deletes still queued took their photos out of every album.
            db.albumItemDao().deleteItems(albumId, db.outboxDao().pendingDeleteFileIds())
            dao.update(album.copy(contentFetchedAt = clock.millis(), itemCount = items.size))
            // The album was opened: what was new in it has been seen (SH-9).
            db.albumActivityDao().markSeen(albumId)
        }
    }

    /** What is new in shared albums and not seen yet (SH-9), newest first. */
    fun activity(account: AccountId): Flow<List<AlbumActivity>> =
        databases.get(account).albumActivityDao().observeUnseen().map { rows ->
            rows.map {
                AlbumActivity(
                    id = it.id,
                    albumId = it.albumId,
                    title = it.title,
                    owner = it.ownerName,
                    added = it.added,
                    newAlbum = it.isNewAlbum,
                    detectedAt = it.detectedAt,
                    remoteName = it.remoteName,
                    sharedWithMe = it.owner != null,
                )
            }
        }.distinctUntilChanged()

    /** "Mark all as seen" (SH-9). */
    suspend fun markActivitySeen(account: AccountId) = databases.get(account).albumActivityDao().markAllSeen()

    /** How many of the album's photos its smart filters pulled in (AL-6). */
    fun filteredCount(account: AccountId, albumId: Long): Flow<Int> =
        databases.get(account).albumItemDao().observeFilteredCount(albumId).distinctUntilChanged()

    /**
     * Sets the smart filters of an own album (AL-6, as iOS `updateAlbum(filters:)`) on the server, then reads its
     * photos again (the server adds the matching ones). Needs the server now: fails with a network error otherwise.
     */
    suspend fun setFilters(account: Account, albumId: Long, filters: AlbumFilters) {
        val db = databases.get(account.id)
        val album = db.albumDao().get(albumId)?.takeIf { it.owner == null } ?: return
        val name = album.remoteName ?: return
        val json = filters.encode()
        service.setFilters(credentials.credentials(account), name, json)
        db.albumDao().get(albumId)?.let { db.albumDao().update(it.copy(filters = json)) }
        refreshContent(account, albumId)
    }

    /**
     * Creates an album (AL-3; a [description] needs Photos with the extended API); it shows at once and is created on
     * the server by the outbox. Returns its id.
     */
    suspend fun create(account: AccountId, name: String, location: String = "", description: String = ""): Long {
        val db = databases.get(account)
        val now = clock.millis()
        val id = db.withTransaction {
            val id = db.albumDao().insert(
                AlbumEntity(
                    name = name,
                    remoteName = null,
                    location = location,
                    description = description,
                    contentFetchedAt = now,
                ),
            )
            queue(db, OutboxOperation.CreateAlbum(id, name, location, description), now)
            id
        }
        scheduler.schedule(delayMillis = 0)
        return id
    }

    /**
     * The user's own album named [name], created when there is none:
     * an import's albums are merged with those of the same name (SPEC §7.18.9, as iOS).
     */
    override suspend fun ownAlbumNamed(account: AccountId, name: String): Long {
        val existing = databases.get(account).albumDao().all()
            .firstOrNull { it.owner == null && it.name == name }
        return existing?.id ?: create(account, name)
    }

    suspend fun rename(account: AccountId, albumId: Long, name: String) {
        val db = databases.get(account)
        val old = db.withTransaction {
            val album = db.albumDao().get(albumId) ?: return@withTransaction null
            if (album.name == name) return@withTransaction null
            db.albumDao().update(album.copy(name = name))
            queue(db, OutboxOperation.RenameAlbum(albumId, name), clock.millis())
            album.name
        } ?: return
        // A chosen cover follows the album (AL-7).
        covers.renamed(account, old, name)
        scheduler.schedule(delayMillis = 0)
    }

    /**
     * "Edit album" (AL-3): name, location and description (Photos with the extended API); what changed is queued and
     * shows at once.
     */
    suspend fun edit(account: AccountId, albumId: Long, name: String, location: String, description: String?) {
        rename(account, albumId, name)
        val db = databases.get(account)
        val queued = db.withTransaction {
            val album = db.albumDao().get(albumId) ?: return@withTransaction false
            val newLocation = location.takeIf { it != album.location }
            val newDescription = description?.takeIf { it != album.description }
            if (newLocation == null && newDescription == null) return@withTransaction false
            db.albumDao().update(
                album.copy(location = newLocation ?: album.location, description = newDescription ?: album.description),
            )
            val before = AlbumFields(album.location, album.description, album.serverCover)
            queue(
                db,
                OutboxOperation.UpdateAlbum(albumId, newLocation, newDescription, before = before),
                clock.millis(),
            )
            true
        }
        if (queued) scheduler.schedule(delayMillis = 0)
    }

    /**
     * "Use as album cover" (AL-7): [fileId] becomes the album's cover, or with null its own cover again. Kept in the
     * covers file shared with iOS (SPEC §11) on every server; with [serverCover] (Photos with the extended API) also
     * set as the album's cover on the server, so the web shows it.
     */
    suspend fun setCover(account: Account, albumId: Long, fileId: Long?, serverCover: Boolean) {
        val db = databases.get(account.id)
        val album = db.albumDao().get(albumId) ?: return
        if (serverCover) {
            db.withTransaction {
                val current = db.albumDao().get(albumId) ?: return@withTransaction
                db.albumDao().update(current.copy(serverCover = fileId))
                val before = AlbumFields(current.location, current.description, current.serverCover)
                queue(
                    db,
                    OutboxOperation.UpdateAlbum(albumId, cover = fileId ?: NO_COVER, before = before),
                    clock.millis(),
                )
            }
            scheduler.schedule(delayMillis = 0)
        }
        covers.choose(account, album.name, fileId)
    }

    /**
     * Deletes the album (not its photos). One the server does not have yet is just dropped with its queue. A shared
     * album is left instead (SH-3): it goes from the user's list, and the server takes out the photos they added.
     */
    suspend fun delete(account: AccountId, albumId: Long) {
        val db = databases.get(account)
        db.withTransaction {
            val album = db.albumDao().get(albumId) ?: return@withTransaction
            if (album.remoteName == null && db.outboxDao().pendingForAlbum(albumId).isNotEmpty()) {
                db.outboxDao().deleteForAlbum(albumId)
                db.albumDao().delete(albumId)
            } else {
                db.albumDao().update(album.copy(deleted = true))
                queue(db, OutboxOperation.DeleteAlbum(albumId), clock.millis())
            }
        }
        scheduler.schedule(delayMillis = 0)
    }

    /**
     * Adds photos to the album (AL-4), also to an album shared with the user (SH-3). Only the user's own files can be
     * added: shared files and others' photos from shared albums are left out and counted. Files already in the album
     * are skipped.
     */
    suspend fun add(account: AccountId, albumId: Long, fileIds: List<Long>): AlbumAddResult {
        val db = databases.get(account)
        val now = clock.millis()
        val result = db.withTransaction {
            if (db.albumDao().get(albumId) == null) return@withTransaction AlbumAddResult(0, 0)
            val present = db.albumItemDao().items(albumId, fileIds).map { it.fileId }.toSet()
            val (own, shared) = albumItems(db, albumId, fileIds.filterNot { it in present })
            db.albumItemDao().upsertItems(own)
            own.forEach { queue(db, OutboxOperation.AddToAlbum(albumId, it), now, fileId = it.fileId) }
            AlbumAddResult(added = own.size, notOwn = shared.size)
        }
        if (result.added > 0) scheduler.schedule(delayMillis = 0)
        return result
    }

    /**
     * [fileIds] as items of the album [albumId], from the index or, for files outside the timeline folders, from the
     * albums they are in: the user's own files first, then the others (shared with the user, or others' photos in
     * shared albums), which can't be in the user's albums.
     */
    internal suspend fun albumItems(
        db: LibraryDatabase,
        albumId: Long,
        fileIds: List<Long>,
    ): Pair<List<AlbumItemEntity>, List<AlbumItemEntity>> {
        val media = db.mediaDao().getAll(fileIds).associateBy { it.fileId }
        val others = db.albumItemDao().anyItems(fileIds.filterNot { it in media }).associateBy { it.fileId }
        val candidates = fileIds.distinct().mapNotNull { fileId ->
            media[fileId]?.toAlbumItem(albumId) ?: others[fileId]?.copy(albumId = albumId, origin = ORIGIN_USER)
        }
        return candidates.partition {
            media[it.fileId]?.mountType.isNullOrEmpty() && MediaPaths.isInOwnFiles(it.path)
        }
    }

    /**
     * A file uploaded into the album (files dropped onto it, SPEC §7.24): added as the server described it after the
     * upload, or as the index knows it when a sync already brought it. A file already in the album is left alone.
     */
    override suspend fun addUploaded(account: AccountId, albumId: Long, file: UploadedMedia) {
        val db = databases.get(account)
        val added = db.withTransaction {
            if (db.albumDao().get(albumId) == null) return@withTransaction false
            if (db.albumItemDao().items(albumId, listOf(file.fileId)).isNotEmpty()) return@withTransaction false
            val item = db.mediaDao().getAll(listOf(file.fileId)).firstOrNull()?.toAlbumItem(albumId)
                ?: file.toAlbumItem(albumId)
            db.albumItemDao().upsertItems(listOf(item))
            queue(db, OutboxOperation.AddToAlbum(albumId, item), clock.millis(), fileId = item.fileId)
            true
        }
        if (added) scheduler.schedule(delayMillis = 0)
    }

    /**
     * An edited copy saved next to [originalFileId] (SPEC §7.16, as iOS `PhotoEditSaving.saveCopy`) goes into the
     * user's own albums the original is in, as far as the device knows their content; where a smart filter pulled the
     * original in, the copy is not added. Returns how many albums it went into.
     */
    suspend fun addCopy(account: AccountId, originalFileId: Long, copy: UploadedMedia): Int {
        val db = databases.get(account)
        val albumIds = db.albumItemDao().itemsOfFiles(listOf(originalFileId))
            .filter { it.origin != ORIGIN_FILTERS }
            .map { it.albumId }
            .distinct()
            .filter { id -> db.albumDao().get(id)?.let { it.owner == null && !it.deleted } == true }
        albumIds.forEach { addUploaded(account, it, copy) }
        return albumIds.size
    }

    /**
     * Removes photos from the album (AL-5), not from the server; sent after the Undo window. Photos a smart filter
     * pulled in cannot be removed and stay; in an album shared with the user only their own photos go (SH-3).
     */
    suspend fun remove(account: AccountId, albumId: Long, fileIds: List<Long>): PendingDelete {
        val db = databases.get(account)
        val now = clock.millis()
        val ids = db.withTransaction {
            val items = removableItems(db, albumId, fileIds)
            db.albumItemDao().deleteItems(albumId, items.map { it.fileId })
            items.map { item ->
                queue(db, OutboxOperation.RemoveFromAlbum(albumId, item), now, fileId = item.fileId, delay = UNDO_MS)
            }
        }
        scheduler.schedule(delayMillis = UNDO_MS)
        return PendingDelete(account, ids)
    }

    /**
     * Ids of [fileIds] that can be removed from the album: not pulled in by a smart filter, and in a shared album the
     * user's own (SH-3).
     */
    suspend fun removable(account: AccountId, albumId: Long, fileIds: List<Long>): List<Long> =
        removableItems(databases.get(account), albumId, fileIds).map { it.fileId }

    private suspend fun removableItems(db: LibraryDatabase, albumId: Long, fileIds: List<Long>): List<AlbumItemEntity> {
        val shared = db.albumDao().get(albumId)?.owner != null
        return db.albumItemDao().items(albumId, fileIds).filter {
            it.origin != ORIGIN_FILTERS && (!shared || MediaPaths.isInOwnFiles(it.path))
        }
    }

    private suspend fun queue(
        db: LibraryDatabase,
        operation: OutboxOperation.AlbumOperation,
        now: Long,
        fileId: Long? = null,
        delay: Long = 0,
    ): Long {
        albumChanges.incrementAndGet()
        return db.outboxDao().upsert(outboxEntity(operation, fileId, etag = null, now = now, due = now + delay))
    }

    private fun AlbumRow.toAlbum() = Album(
        id = id,
        name = name,
        location = location,
        itemCount = itemCount,
        cover = coverFileId?.let { AlbumCover(it, coverEtag.orEmpty(), coverBlurHash) },
        dateStart = dateStart,
        dateEnd = dateEnd,
        // A shared album's name is its title, without the owner the server adds (SH-3).
        synced = (remoteName == name || owner != null) && pending == 0,
        availableOffline = offline,
        description = description,
        lastModified = lastModified,
        coverChosen = coverChosen,
        owner = owner?.let { AlbumOwner(it, ownerName ?: it) },
        collaborators = decodeCollaborators(collaborators),
        filters = AlbumFilters.decode(filters),
    )

    companion object {
        const val ORIGIN_USER = "user"
        const val ORIGIN_FILTERS = "filters"

        /** `nc:cover` of an album without a chosen cover. */
        private const val NO_COVER = -1L

        /** The album list is expensive for the server (it counts every album's photos). */
        const val REFRESH_INTERVAL_MS = 10 * 60 * 1000L

        /** Readings of the album lists before a refresh settles for one an album change raced with. */
        private const val MAX_LISTING_ATTEMPTS = 3
        private const val UNDO_MS = com.nextcloud.photos.core.data.outbox.Outbox.UNDO_WINDOW_MS
    }
}
