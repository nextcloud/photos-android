/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.outbox

import com.nextcloud.photos.core.data.outbox.OutboxOperation.TagChange
import com.nextcloud.photos.core.database.library.LibraryDatabase
import com.nextcloud.photos.core.database.library.TagMemberEntity

/**
 * The local side of a [TagChange] (SPEC §7.10): who has the tag changes at once (search, the info pane and the tag's
 * grid follow), and the tag's files are read from the server again at the next refresh, whether the change is sent or
 * refused.
 */
internal object TagChanges {
    suspend fun apply(db: LibraryDatabase, change: TagChange) {
        val dao = db.tagDao()
        if (change.assign) {
            dao.addMembers(listOf(TagMemberEntity(change.tagId, change.fileId)))
        } else {
            dao.removeMember(change.tagId, change.fileId)
            dao.deleteItem(change.tagId, change.fileId)
        }
        dao.invalidateMembers(change.tagId)
    }

    /** Undoes [apply] after the server refused the change for good. */
    suspend fun revert(db: LibraryDatabase, change: TagChange) {
        val dao = db.tagDao()
        if (change.assign) {
            dao.removeMember(change.tagId, change.fileId)
        } else {
            dao.addMembers(listOf(TagMemberEntity(change.tagId, change.fileId)))
            change.item?.let { dao.upsertItems(listOf(it)) }
        }
        dao.invalidateMembers(change.tagId)
    }

    /** Applies the changes still queued over what was just read from the server. */
    suspend fun reapplyPending(db: LibraryDatabase) {
        db.outboxDao().pendingOfKind(KIND).forEach { entity ->
            (entity.operation() as? TagChange)?.let { apply(db, it) }
        }
    }

    /** The outbox `kind` of tag changes. */
    val KIND: String = TagChange::class.simpleName.orEmpty()
}
