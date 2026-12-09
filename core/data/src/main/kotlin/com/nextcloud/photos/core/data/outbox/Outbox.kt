/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.outbox

import androidx.room.withTransaction
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.tags.toEntity
import com.nextcloud.photos.core.database.library.LibraryDatabase
import com.nextcloud.photos.core.database.library.MediaCaptureEntity
import com.nextcloud.photos.core.database.library.MediaEntity
import com.nextcloud.photos.core.database.library.OutboxEntity
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.ArchivePaths
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaPaths
import com.nextcloud.photos.core.model.MetadataEdit
import com.nextcloud.photos.core.model.Tag
import com.nextcloud.photos.core.network.AlbumService
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.FileOperations
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.tags.TagService
import kotlinx.coroutines.flow.Flow
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

/** What [Outbox.delete] (or a removal from an album) queued, for Undo. */
data class PendingDelete(val account: AccountId, val operationIds: List<Long>)

/** What [Outbox.archive] queued, for Undo: the moves by file id. */
data class PendingArchive(val account: AccountId, val archived: Boolean, val operations: Map<Long, Long>) {
    val count: Int get() = operations.size
}

/**
 * The outbox (SPEC §4.2, as iOS §5.4.5): writes are applied to the index at once and sent later by [OutboxWorker].
 * Connection problems retry with exponential backoff up to an hour; permanent failures undo the optimistic change.
 * Operations of one file, and of one album, are sent one after another in the order they were queued.
 */
@Suppress("TooManyFunctions") // one entry per kind of queued write; sending is shared
@Singleton
class Outbox @Inject constructor(
    private val databases: LibraryDatabases,
    private val credentials: AccountCredentialsProvider,
    private val files: FileOperations,
    albums: AlbumService,
    private val scheduler: OutboxScheduler,
    private val clock: Clock,
    private val tags: TagService,
) {
    private val albumOperations = AlbumOperations(albums)

    fun pendingCount(account: AccountId): Flow<Int> = databases.get(account).outboxDao().observePendingCount()

    /**
     * Favourite or not, for files of the index and files only known from folders (FS-1), tags (TG-3), people (PE-3) or
     * albums (AL-2); not for others' photos in shared albums, which only their owner can favourite (SH-3).
     */
    suspend fun setFavorite(account: AccountId, fileIds: List<Long>, favorite: Boolean) {
        val db = databases.get(account)
        val now = clock.millis()
        db.withTransaction {
            val rows = db.mediaDao().getAll(fileIds).map { Triple(it.fileId, it.etag, it.path) }
            val known = rows.map { it.first }.toSet()
            val folderOnly = db.folderDao().anyItems(fileIds.filterNot { it in known })
                .map { Triple(it.fileId, it.etag, it.path) }
            val inFolders = known + folderOnly.map { it.first }
            val tagOnly = db.tagDao().anyItems(fileIds.filterNot { it in inFolders })
                .map { Triple(it.fileId, it.etag, it.path) }
            val tagged = inFolders + tagOnly.map { it.first }
            val personOnly = db.personDao().anyItems(fileIds.filterNot { it in tagged })
                .map { Triple(it.fileId, it.etag, it.path) }
            val elsewhere = tagged + personOnly.map { it.first }
            val albumOnly = db.albumItemDao().anyItems(fileIds.filterNot { it in elsewhere })
                .filter { MediaPaths.isInOwnFiles(it.path) }
                .map { Triple(it.fileId, it.etag, it.path) }
            val all = rows + folderOnly + tagOnly + personOnly + albumOnly
            db.mediaDao().setFavorite(known.toList(), favorite)
            db.albumItemDao().setFavorite(all.map { it.first }, favorite)
            db.folderDao().setFavorite(all.map { it.first }, favorite)
            db.tagDao().setFavorite(all.map { it.first }, favorite)
            db.personDao().setFavorite(all.map { it.first }, favorite)
            all.forEach { (fileId, etag, path) ->
                db.outboxDao().upsert(outboxEntity(OutboxOperation.Favorite(path, favorite), fileId, etag, now))
            }
        }
        scheduler.schedule(delayMillis = 0)
    }

    /**
     * Removes the photos from the library and its albums now and moves them to the server's trash after
     * [UNDO_WINDOW_MS], so Undo within that time never touches the server. Others' photos in shared albums are not
     * the user's to delete and stay (SH-3).
     */
    suspend fun delete(account: AccountId, fileIds: List<Long>): PendingDelete {
        val db = databases.get(account)
        val now = clock.millis()
        val ids = db.withTransaction {
            val rows = db.mediaDao().getAll(fileIds).associateBy { it.fileId }
            val albumItems = db.albumItemDao().itemsOfFiles(fileIds).filter { MediaPaths.isInOwnFiles(it.path) }
                .groupBy { it.fileId }
            val folderItems = db.folderDao().itemsOfFiles(fileIds).groupBy { it.fileId }
            val tagItems = db.tagDao().itemsOfFiles(fileIds).groupBy { it.fileId }
            val personItems = db.personDao().itemsOfFiles(fileIds).groupBy { it.fileId }
            val deletable = fileIds.distinct().filter {
                it in rows || it in albumItems || it in folderItems || it in tagItems || it in personItems
            }
            db.mediaDao().delete(rows.keys.toList())
            db.albumItemDao().deleteItemsOfFiles(deletable)
            db.folderDao().deleteItemsOfFiles(deletable)
            db.tagDao().deleteItemsOfFiles(deletable)
            db.personDao().deleteItemsOfFiles(deletable)
            deletable.mapNotNull { fileId ->
                val row = rows[fileId]
                val places = albumItems[fileId].orEmpty()
                val folders = folderItems[fileId].orEmpty()
                val tagged = tagItems[fileId].orEmpty()
                val faces = personItems[fileId].orEmpty()
                val path = row?.path ?: folders.firstOrNull()?.path ?: tagged.firstOrNull()?.path
                    ?: faces.firstOrNull()?.path ?: places.firstOrNull()?.path ?: return@mapNotNull null
                val etag = row?.etag ?: folders.firstOrNull()?.etag ?: tagged.firstOrNull()?.etag
                    ?: faces.firstOrNull()?.etag ?: places.first().etag
                val operation = OutboxOperation.Delete(path, etag, row, places, folders, tagged, faces)
                db.outboxDao().upsert(outboxEntity(operation, fileId, etag, now, now + UNDO_WINDOW_MS))
            }
        }
        scheduler.schedule(delayMillis = UNDO_WINDOW_MS)
        return PendingDelete(account, ids)
    }

    /**
     * Gives the files the tag ([assign]) or takes it away (SPEC §7.10, as iOS `setTag`): who has it changes at once
     * (search, the info pane, the tag's grid) and the server follows when the connection allows. Files that already
     * are as wanted are left alone. Returns how many files change.
     */
    suspend fun setTag(account: AccountId, fileIds: List<Long>, tag: Tag, assign: Boolean): Int {
        val db = databases.get(account)
        val now = clock.millis()
        val count = db.withTransaction {
            val dao = db.tagDao()
            if (dao.get(tag.id) == null) dao.upsert(listOf(tag.toEntity()))
            val have = dao.membersOf(fileIds).filter { it.tagId == tag.id }.map { it.fileId }.toSet()
            val changes = fileIds.distinct().filter { (it in have) != assign }
            changes.forEach { fileId ->
                val item = if (assign) null else dao.item(tag.id, fileId)
                val change = OutboxOperation.TagChange(fileId, tag.id, tag.name, assign, item)
                TagChanges.apply(db, change)
                db.outboxDao().upsert(outboxEntity(change, fileId, etag = null, now))
            }
            changes.size
        }
        if (count > 0) scheduler.schedule(delayMillis = 0)
        return count
    }

    /**
     * Changes capture times and positions as server metadata (SPEC §7.16, Nextcloud 35+): the index follows at once
     * and the server when the connection allows. [captures] are the EXIF captures the index read for the photos (for
     * a refused change). Returns how many were queued.
     */
    suspend fun setMetadata(
        account: AccountId,
        changes: List<Pair<MediaItem, MetadataEdit>>,
        captures: Map<Long, MediaCaptureEntity> = emptyMap(),
    ): Int {
        val db = databases.get(account)
        val now = clock.millis()
        val queued = changes.filterNot { (_, edit) -> edit.isEmpty }
        db.withTransaction {
            queued.forEach { (item, edit) ->
                val capture = captures[item.fileId]?.takeIf { it.etag == item.etag }
                val operation = OutboxOperation.SetMetadata(item.path, edit, MetadataBefore.of(item, capture))
                MetadataChanges.apply(db, edit, item.etag)
                db.outboxDao().upsert(outboxEntity(operation, item.fileId, item.etag, now))
            }
        }
        if (queued.isNotEmpty()) scheduler.schedule(delayMillis = 0)
        return queued.size
    }

    /**
     * Archives ([archive] true) or unarchives the files (SPEC §7.13): their rows move into or out of the archive at
     * once, and the server moves them to `/.archive/<path>` or back. Files already where they should be, and files
     * that are not the user's own ([canMove], as the web app) are left alone. An unarchived file that is not below a
     * timeline folder ([timelineFolders]) leaves the index. Returns what was queued, for Undo.
     */
    suspend fun archive(
        account: AccountId,
        fileIds: List<Long>,
        archive: Boolean,
        timelineFolders: List<String>,
        canMove: (MediaEntity) -> Boolean = { true },
    ): PendingArchive {
        val db = databases.get(account)
        val now = clock.millis()
        val queued = db.withTransaction {
            db.mediaDao().getAll(fileIds.distinct())
                .filter { ArchivePaths.isArchived(it.path) != archive && canMove(it) }
                .associate { row ->
                    val target = if (archive) ArchivePaths.archived(row.path) else ArchivePaths.original(row.path)
                    val root = if (archive) ArchivePaths.ROOT else timelineRoot(target, timelineFolders)
                    if (root == null) {
                        db.mediaDao().delete(listOf(row.fileId))
                    } else {
                        db.mediaDao().move(row.fileId, target, root)
                    }
                    val operation = OutboxOperation.Move(row.path, target, row)
                    row.fileId to db.outboxDao().upsert(outboxEntity(operation, row.fileId, row.etag, now))
                }
        }
        if (queued.isNotEmpty()) scheduler.schedule(delayMillis = 0)
        return PendingArchive(account, archive, queued)
    }

    /**
     * Undo of [archive]: moves that were not sent yet are taken back, the others are moved back. Returns how many
     * files go back.
     */
    suspend fun undo(pending: PendingArchive, timelineFolders: List<String>): Int {
        val db = databases.get(pending.account)
        val sent = db.withTransaction {
            pending.operations.filter { (_, id) ->
                val entity = db.outboxDao().get(id)?.takeIf { it.state == OUTBOX_QUEUED && it.attempts == 0 }
                if (entity != null) {
                    db.outboxDao().delete(id)
                    (entity.operation() as? OutboxOperation.Move)?.let { db.mediaDao().upsert(listOf(it.row)) }
                }
                entity == null
            }.keys.toList()
        }
        if (sent.isNotEmpty()) archive(pending.account, sent, !pending.archived, timelineFolders)
        return pending.count
    }

    /**
     * Undo of [delete] or of a removal from an album: what is still queued is taken back and its rows return. Returns
     * how many came back.
     */
    suspend fun undo(pending: PendingDelete): Int {
        val db = databases.get(pending.account)
        return db.withTransaction {
            pending.operationIds.count { id ->
                val entity = db.outboxDao().get(id)?.takeIf { it.state == OUTBOX_QUEUED } ?: return@count false
                db.outboxDao().delete(id)
                restore(db, entity.operation())
                true
            }
        }
    }

    /** Sends what is due for [account]; returns when the next operation is due (epoch millis) or null. */
    suspend fun run(account: Account): Long? {
        val db = databases.get(account.id)
        val dao = db.outboxDao()
        val credentials = credentials.credentials(account)
        for (queued in dao.due(clock.millis(), BATCH)) {
            // A failed album create earlier in this batch may have dropped it.
            val entity = dao.get(queued.id)?.takeIf { isNext(db, it) } ?: continue
            val operation = entity.operation()
            val error = runCatching { send(db, operation, credentials) }.exceptionOrNull()
            when {
                error == null || isDone(operation, error) -> {
                    dao.delete(entity.id)
                    if (operation is OutboxOperation.AlbumOperation) albumOperations.applied(db, operation)
                }

                isTransient(error) ->
                    dao.upsert(entity.copy(attempts = entity.attempts + 1, nextAttemptAt = backoff(entity.attempts)))

                else -> {
                    PhotosLog.w(TAG, "Operation ${entity.kind} failed for good", error)
                    dao.delete(entity.id)
                    revert(db, entity.fileId, operation)
                }
            }
        }
        return dao.nextAttemptAt()
    }

    /** Never two operations for one file or one album at the same time: earlier ones go first. */
    private suspend fun isNext(db: LibraryDatabase, entity: OutboxEntity): Boolean {
        val dao = db.outboxDao()
        val fileId = entity.fileId
        val albumId = entity.albumId
        return (fileId == null || dao.earlierFor(fileId, entity.id) == 0) &&
            (albumId == null || dao.earlierForAlbum(albumId, entity.id) == 0)
    }

    private suspend fun send(db: LibraryDatabase, operation: OutboxOperation, credentials: ClientCredentials) =
        when (operation) {
            is OutboxOperation.Favorite -> files.setFavorite(credentials, operation.path, operation.favorite)

            is OutboxOperation.Delete -> files.delete(credentials, operation.path, operation.etag)

            is OutboxOperation.Move -> files.move(credentials, operation.source, operation.target)

            is OutboxOperation.AlbumOperation -> albumOperations.send(db, operation, credentials)

            is OutboxOperation.SetMetadata -> operation.edit.let {
                files.setMetadata(
                    credentials,
                    operation.path,
                    it.serverTime,
                    it.latitude,
                    it.longitude,
                    it.removeLocation,
                )
            }

            is OutboxOperation.TagChange -> if (operation.assign) {
                tags.assign(credentials, operation.fileId, operation.tagId)
            } else {
                tags.unassign(credentials, operation.fileId, operation.tagId)
            }
        }

    /** A delete of a file that is gone already succeeded; album operations have their own cases. */
    private fun isDone(operation: OutboxOperation, error: Throwable) = when (operation) {
        is OutboxOperation.Delete -> (error as? NetworkException)?.httpStatus == HTTP_NOT_FOUND

        is OutboxOperation.AlbumOperation -> albumOperations.isDone(operation, error)

        // A tag the file has already (409) or lacks (404) is settled in android-library.
        is OutboxOperation.Favorite, is OutboxOperation.Move, is OutboxOperation.TagChange,
        is OutboxOperation.SetMetadata,
        -> false
    }

    private fun isTransient(error: Throwable): Boolean {
        val network = error as? NetworkException ?: return true
        val status = network.httpStatus
        return network.failure == NetworkFailure.UNREACHABLE ||
            network.failure == NetworkFailure.MAINTENANCE ||
            status == HTTP_LOCKED || status == HTTP_TOO_MANY || (status != null && status >= HTTP_SERVER_ERROR)
    }

    /** Undo the optimistic change; the next sync fixes anything else. */
    private suspend fun revert(db: LibraryDatabase, fileId: Long?, operation: OutboxOperation) {
        when (operation) {
            is OutboxOperation.Favorite -> fileId?.let {
                db.mediaDao().setFavorite(listOf(it), !operation.favorite)
                db.albumItemDao().setFavorite(listOf(it), !operation.favorite)
                db.folderDao().setFavorite(listOf(it), !operation.favorite)
            }

            is OutboxOperation.Delete -> restore(db, operation)

            // The file stays where it was; the next sync puts anything else right.
            is OutboxOperation.Move -> db.mediaDao().upsert(listOf(operation.row))

            is OutboxOperation.AlbumOperation -> albumOperations.revert(db, operation)

            is OutboxOperation.TagChange -> TagChanges.revert(db, operation)

            is OutboxOperation.SetMetadata -> fileId?.let {
                MetadataChanges.revert(db, it, operation.edit, operation.before)
            }
        }
    }

    /** Puts back the rows a queued delete or removal from an album took away. */
    private suspend fun restore(db: LibraryDatabase, operation: OutboxOperation) {
        when (operation) {
            is OutboxOperation.Delete -> {
                operation.row?.let { db.mediaDao().upsert(listOf(it)) }
                db.albumItemDao().upsertItems(operation.albumItems.filter { db.albumDao().get(it.albumId) != null })
                db.folderDao().upsertItems(operation.folderItems)
                db.tagDao().upsertItems(operation.tagItems)
                db.personDao().upsertItems(operation.personItems.filter { db.personDao().get(it.personId) != null })
            }

            is OutboxOperation.RemoveFromAlbum -> albumOperations.revert(db, operation)

            else -> Unit
        }
    }

    private fun backoff(attempts: Int): Long =
        clock.millis() + min(MAX_BACKOFF_MS, FIRST_BACKOFF_MS shl min(attempts, MAX_SHIFT))

    companion object {
        /** How long the Undo snackbar keeps a delete local. */
        const val UNDO_WINDOW_MS = 8_000L
        private const val TAG = "Outbox"
        private const val BATCH = 50
        private const val FIRST_BACKOFF_MS = 15_000L
        private const val MAX_BACKOFF_MS = 60 * 60 * 1000L
        private const val MAX_SHIFT = 8
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_LOCKED = 423
        private const val HTTP_TOO_MANY = 429
        private const val HTTP_SERVER_ERROR = 500
    }
}

/** The timeline folder [path] is in, or null when it is in none (it then leaves the library). */
private fun timelineRoot(path: String, timelineFolders: List<String>): String? = timelineFolders
    .filter { folder -> folder == "/" || path.startsWith(folder.trimEnd('/') + "/") }
    .maxByOrNull { it.length }
