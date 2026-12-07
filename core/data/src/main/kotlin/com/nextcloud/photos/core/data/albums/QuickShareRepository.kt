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
import com.nextcloud.photos.core.database.library.AlbumEntity
import com.nextcloud.photos.core.database.library.AlbumItemEntity
import com.nextcloud.photos.core.domain.sharing.QuickShare
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.network.AlbumService
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.RemoteAlbum
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.Clock
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/** What a selection gives for a quick share (SH-4): the user's own files go into the album, the others can't. */
data class QuickShareSelection(val own: Int, val notOwn: Int)

/** A quick share made: the new album (here and on the server) and its public link's token. */
data class QuickShareResult(
    val albumId: Long,
    val albumName: String,
    val token: String,
    val added: Int,
    val notOwn: Int,
)

/** A selection without own files: nothing can go into an album, so no link can be made. */
class NothingToShareException : Exception("No own files in the selection")

/**
 * Quick share of a selection (SPEC §7.6 SH-4, photos-apple `SessionModel.quickShare` and photos-extended-api.md
 * quick-share-selection): a new album "Shared on <date>" (" (2)" … when the name is taken) with the user's own photos
 * and a public link. Unlike the album changes of AL-*, it is not queued in the outbox: the link's token comes from the
 * server and the user waits for the link, so it needs a connection, as on iOS. When a step fails the album is deleted
 * again on the server; only a finished quick share is written to the index, where it shows as an own album.
 */
@Singleton
class QuickShareRepository @Inject constructor(
    private val databases: LibraryDatabases,
    private val credentials: AccountCredentialsProvider,
    private val service: AlbumService,
    private val albums: AlbumRepository,
    private val clock: Clock,
) {
    /** How many of [fileIds] can be shared by link (own files) and how many not. */
    suspend fun selection(account: AccountId, fileIds: List<Long>): QuickShareSelection {
        val (own, others) = items(account, fileIds)
        return QuickShareSelection(own.size, others.size)
    }

    /**
     * Creates the album named [title] (a free variant of it) with the own files of [fileIds], adds a public link and
     * returns it. [onProgress] gets the number of photos copied so far and the total. Throws [NothingToShareException]
     * without own files, the [NetworkException] of the step that failed otherwise (after deleting the album again).
     */
    suspend fun share(
        account: Account,
        fileIds: List<Long>,
        title: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): QuickShareResult {
        val (own, others) = items(account.id, fileIds)
        if (own.isEmpty()) throw NothingToShareException()
        val client = credentials.credentials(account)
        val name = create(account.id, client, QuickShare.safeTitle(title))
        var made = false
        try {
            onProgress(0, own.size)
            copyIn(client, name, own, onProgress)
            service.setCollaborators(client, name, listOf(AlbumCollaborator.newLink()))
            val remote = service.album(client, name)
            val token = remote.collaborators.firstOrNull { it.type == AlbumCollaborator.Type.LINK }?.id
                ?.takeIf { it.isNotEmpty() }
                ?: throw NetworkException(NetworkFailure.OTHER, "The album has no link token")
            made = true
            val albumId = remember(account.id, remote, own)
            return QuickShareResult(albumId, name, token, own.size, others.size)
        } finally {
            // Also when the user left meanwhile (cancelled).
            if (!made) rollBack(client, name)
        }
    }

    private suspend fun items(
        account: AccountId,
        fileIds: List<Long>,
    ): Pair<List<AlbumItemEntity>, List<AlbumItemEntity>> {
        val db = databases.get(account)
        // Files whose delete is queued are on their way to the trash.
        val deleting = db.outboxDao().pendingDeleteFileIds().toSet()
        return albums.albumItems(db, NO_ALBUM, fileIds.filterNot { it in deleting })
    }

    /**
     * MKCOL of the first free name: names of the albums here are skipped, and a 405 (an album of that name the
     * server has but this device has not seen yet) tries the next one.
     */
    private suspend fun create(account: AccountId, client: ClientCredentials, title: String): String {
        val taken = databases.get(account).albumDao().all().filter { it.owner == null }
            .flatMap { listOfNotNull(it.name, it.remoteName) }.toSet()
        QuickShare.names(title).filterNot { it in taken }.take(QuickShare.MAX_NAME_ATTEMPTS).forEach { name ->
            try {
                service.create(client, name, location = null)
                return name
            } catch (e: NetworkException) {
                if (e.httpStatus != HTTP_METHOD_NOT_ALLOWED) throw e
            }
        }
        throw NetworkException(NetworkFailure.OTHER, "No free album name")
    }

    /** COPY of each file into the album, [QuickShare.PARALLEL_ADDS] at a time; 409 (in it already) is fine. */
    private suspend fun copyIn(
        client: ClientCredentials,
        name: String,
        items: List<AlbumItemEntity>,
        onProgress: (Int, Int) -> Unit,
    ) = coroutineScope {
        val permits = Semaphore(QuickShare.PARALLEL_ADDS)
        val done = AtomicInteger()
        items.map { item ->
            async {
                permits.withPermit {
                    try {
                        service.add(client, name, item.path)
                    } catch (e: NetworkException) {
                        if (e.httpStatus != HTTP_CONFLICT) throw e
                    }
                    onProgress(done.incrementAndGet(), items.size)
                }
            }
        }.awaitAll()
    }

    /** Deletes the half-made album again. */
    private suspend fun rollBack(client: ClientCredentials, name: String) = withContext(NonCancellable) {
        try {
            service.delete(client, name)
        } catch (e: NetworkException) {
            PhotosLog.w(TAG, "Could not delete the quick share album again", e)
        }
    }

    /** The new album in the index with its photos and link, so it shows among the albums at once. */
    private suspend fun remember(account: AccountId, remote: RemoteAlbum, items: List<AlbumItemEntity>): Long {
        val db = databases.get(account)
        return db.withTransaction {
            val dao = db.albumDao()
            val existing = dao.all().firstOrNull { it.owner == null && it.remoteName == remote.name }
            val entity = (existing ?: AlbumEntity(name = remote.name, remoteName = remote.name)).copy(
                itemCount = remote.itemCount ?: items.size,
                lastPhoto = remote.lastPhotoFileId,
                dateStart = remote.dateStart,
                dateEnd = remote.dateEnd,
                lastModified = remote.lastModified,
                collaborators = encodeCollaborators(remote.collaborators),
                contentFetchedAt = clock.millis(),
            )
            val id = if (existing == null) dao.insert(entity) else entity.id.also { dao.update(entity) }
            db.albumItemDao().upsertItems(items.map { it.copy(albumId = id) })
            id
        }
    }

    private companion object {
        const val TAG = "QuickShare"
        const val HTTP_METHOD_NOT_ALLOWED = 405
        const val HTTP_CONFLICT = 409

        /** Items are looked up before the album exists. */
        const val NO_ALBUM = 0L
    }
}
