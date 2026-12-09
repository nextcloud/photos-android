/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.outbox

import com.nextcloud.photos.core.database.library.AlbumItemEntity
import com.nextcloud.photos.core.database.library.FolderItemEntity
import com.nextcloud.photos.core.database.library.MediaEntity
import com.nextcloud.photos.core.database.library.OutboxEntity
import com.nextcloud.photos.core.database.library.PersonItemEntity
import com.nextcloud.photos.core.database.library.TagItemEntity
import com.nextcloud.photos.core.model.MetadataEdit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A queued write (SPEC §4.2), stored as JSON in the outbox table. */
@Serializable
sealed interface OutboxOperation {
    @Serializable
    @SerialName("favorite")
    data class Favorite(val path: String, val favorite: Boolean) : OutboxOperation

    /**
     * Move to the server's trash bin (SPEC §2 Deleting). [row] is the removed index row and [albumItems] its places in
     * albums (the server takes a deleted file out of every album), [folderItems] its rows in the Folders views
     * (FS-1, FS-2), [tagItems] in the tags' grids (TG-3) and [personItems] in the people's (PE-3), so Undo and a failed
     * delete can put them back.
     */
    @Serializable
    @SerialName("delete")
    data class Delete(
        val path: String,
        val etag: String,
        val row: MediaEntity?,
        val albumItems: List<AlbumItemEntity> = emptyList(),
        val folderItems: List<FolderItemEntity> = emptyList(),
        val tagItems: List<TagItemEntity> = emptyList(),
        val personItems: List<PersonItemEntity> = emptyList(),
    ) : OutboxOperation

    /**
     * Archive or unarchive (SPEC §7.13): move the file from [source] to [target] (below or out of `/.archive`). [row]
     * is the index row as it was, so a refused move and Undo can put it back.
     */
    @Serializable
    @SerialName("move")
    data class Move(val source: String, val target: String, val row: MediaEntity) : OutboxOperation

    /**
     * Gives the file [fileId] the system tag [tagId] ([assign]) or takes it away (SPEC §7.10, as iOS
     * `PendingOperation.tag`). [item] is the photo's row in the tag's grid that a removal took away, for a refused
     * removal.
     */
    @Serializable
    @SerialName("tag")
    data class TagChange(
        val fileId: Long,
        val tagId: Long,
        val tagName: String,
        val assign: Boolean,
        val item: TagItemEntity? = null,
    ) : OutboxOperation

    /**
     * Changes the capture time and/or position of the file at [path] as server metadata (SPEC §7.16, Nextcloud 35+,
     * as iOS `PendingOperation.setMetadata`). [before] is what the index had, for a refused change.
     */
    @Serializable
    @SerialName("metadata")
    data class SetMetadata(val path: String, val edit: MetadataEdit, val before: MetadataBefore) : OutboxOperation

    /** An operation on the album with the local id [albumId] (AL-1…AL-5); they run in queue order per album. */
    sealed interface AlbumOperation : OutboxOperation {
        val albumId: Long
    }

    @Serializable
    @SerialName("album-create")
    data class CreateAlbum(
        override val albumId: Long,
        val name: String,
        val location: String = "",
        val description: String = "",
    ) : AlbumOperation

    /**
     * Sets the album's location, description (AL-3) or server cover (AL-7, -1 for none); null leaves one as it is.
     * [before] is what the album had, for a refused change.
     */
    @Serializable
    @SerialName("album-update")
    data class UpdateAlbum(
        override val albumId: Long,
        val location: String? = null,
        val description: String? = null,
        val cover: Long? = null,
        val before: AlbumFields = AlbumFields(),
    ) : AlbumOperation

    @Serializable
    @SerialName("album-rename")
    data class RenameAlbum(override val albumId: Long, val name: String) : AlbumOperation

    @Serializable
    @SerialName("album-delete")
    data class DeleteAlbum(override val albumId: Long) : AlbumOperation

    /** [item] is the row shown in the album meanwhile; a failure takes it out again. */
    @Serializable
    @SerialName("album-add")
    data class AddToAlbum(override val albumId: Long, val item: AlbumItemEntity) : AlbumOperation

    /** [item] is the removed row, for Undo and a failure. */
    @Serializable
    @SerialName("album-remove")
    data class RemoveFromAlbum(override val albumId: Long, val item: AlbumItemEntity) : AlbumOperation
}

/** An album's fields that [OutboxOperation.UpdateAlbum] changes. */
@Serializable
data class AlbumFields(val location: String = "", val description: String = "", val cover: Long? = null)

internal val outboxJson = Json { ignoreUnknownKeys = true }

internal const val OUTBOX_QUEUED = "QUEUED"

internal fun OutboxEntity.operation(): OutboxOperation =
    outboxJson.decodeFromString(OutboxOperation.serializer(), payload)

/** The outbox row of [operation], due at [due] (epoch millis). */
internal fun outboxEntity(operation: OutboxOperation, fileId: Long?, etag: String?, now: Long, due: Long = now) =
    OutboxEntity(
        kind = operation::class.simpleName.orEmpty(),
        payload = outboxJson.encodeToString(OutboxOperation.serializer(), operation),
        fileId = fileId,
        etag = etag,
        state = OUTBOX_QUEUED,
        createdAt = now,
        nextAttemptAt = due,
        albumId = (operation as? OutboxOperation.AlbumOperation)?.albumId,
    )
