/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.outbox

import com.nextcloud.photos.core.data.outbox.OutboxOperation.AddToAlbum
import com.nextcloud.photos.core.data.outbox.OutboxOperation.AlbumOperation
import com.nextcloud.photos.core.data.outbox.OutboxOperation.CreateAlbum
import com.nextcloud.photos.core.data.outbox.OutboxOperation.DeleteAlbum
import com.nextcloud.photos.core.data.outbox.OutboxOperation.RemoveFromAlbum
import com.nextcloud.photos.core.data.outbox.OutboxOperation.RenameAlbum
import com.nextcloud.photos.core.data.outbox.OutboxOperation.UpdateAlbum
import com.nextcloud.photos.core.database.library.LibraryDatabase
import com.nextcloud.photos.core.network.AlbumService
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure

/**
 * Sends album operations (AL-1…AL-5; SH-3 on albums shared with the user) and settles them in the index: the
 * album's server name after a create or rename, the row after a delete; a permanent failure undoes the optimistic
 * change.
 */
internal class AlbumOperations(private val albums: AlbumService) {

    suspend fun send(db: LibraryDatabase, operation: AlbumOperation, credentials: ClientCredentials) {
        if (operation is CreateAlbum) {
            albums.create(
                credentials,
                operation.name,
                operation.location.ifEmpty { null },
                operation.description.ifEmpty { null },
            )
            return
        }
        // Earlier operations of the album ran first, so its server name is current.
        val album = db.albumDao().get(operation.albumId)
        val name = album?.remoteName ?: throw NetworkException(NetworkFailure.OTHER, "Album no longer on this device")
        // An album shared with the user (SH-3): delete leaves it, adds and removes go to its place in `sharedalbums`.
        val shared = album.owner != null
        when (operation) {
            is RenameAlbum -> albums.rename(credentials, name, operation.name)

            is DeleteAlbum -> albums.delete(credentials, name, shared)

            is AddToAlbum -> albums.add(credentials, name, operation.item.path, shared)

            is RemoveFromAlbum -> albums.remove(credentials, name, operation.item.childName, shared)

            is UpdateAlbum -> albums.update(
                credentials,
                name,
                location = operation.location,
                description = operation.description,
                cover = operation.cover,
            )

            is CreateAlbum -> Unit
        }
    }

    /**
     * The server has it already: an album of that name exists (405 on create; it is then used), the file is in the
     * album (409 on add), the album or file is gone (404 on delete and remove).
     */
    fun isDone(operation: AlbumOperation, error: Throwable): Boolean {
        val status = (error as? NetworkException)?.httpStatus
        return when (operation) {
            is CreateAlbum -> status == HTTP_METHOD_NOT_ALLOWED
            is AddToAlbum -> status == HTTP_CONFLICT
            is DeleteAlbum, is RemoveFromAlbum -> status == HTTP_NOT_FOUND
            is RenameAlbum, is UpdateAlbum -> false
        }
    }

    /** After the server took [operation]. */
    suspend fun applied(db: LibraryDatabase, operation: AlbumOperation) {
        val dao = db.albumDao()
        val album = dao.get(operation.albumId) ?: return
        when (operation) {
            is CreateAlbum -> {
                dao.deleteOthers(operation.name, keep = album.id)
                dao.update(album.copy(remoteName = operation.name))
            }

            is RenameAlbum -> dao.update(album.copy(remoteName = operation.name))

            is DeleteAlbum -> dao.delete(album.id)

            is AddToAlbum, is RemoveFromAlbum, is UpdateAlbum -> Unit
        }
    }

    /** The server refused [operation] for good; the next refresh fixes anything else. */
    suspend fun revert(db: LibraryDatabase, operation: AlbumOperation) {
        val dao = db.albumDao()
        val album = dao.get(operation.albumId) ?: return
        when (operation) {
            is CreateAlbum -> {
                db.outboxDao().deleteForAlbum(album.id)
                dao.delete(album.id)
            }

            is RenameAlbum -> dao.update(album.copy(name = album.remoteName ?: album.name))

            is DeleteAlbum -> dao.update(album.copy(deleted = false))

            is AddToAlbum -> db.albumItemDao().deleteItems(album.id, listOf(operation.item.fileId))

            is RemoveFromAlbum -> db.albumItemDao().upsertItems(listOf(operation.item))

            is UpdateAlbum -> dao.update(
                album.copy(
                    location = if (operation.location != null) operation.before.location else album.location,
                    description = if (operation.description != null) {
                        operation.before.description
                    } else {
                        album.description
                    },
                    serverCover = if (operation.cover != null) operation.before.cover else album.serverCover,
                ),
            )
        }
    }

    private companion object {
        const val HTTP_NOT_FOUND = 404
        const val HTTP_METHOD_NOT_ALLOWED = 405
        const val HTTP_CONFLICT = 409
    }
}
