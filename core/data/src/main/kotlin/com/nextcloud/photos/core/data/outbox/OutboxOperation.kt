/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.outbox

import com.nextcloud.photos.core.database.library.MediaEntity
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A queued write (SPEC §4.2), stored as JSON in the outbox table. */
@Serializable
sealed interface OutboxOperation {
    @Serializable
    @SerialName("favorite")
    data class Favorite(val path: String, val favorite: Boolean) : OutboxOperation

    /**
     * Move to the server's trash bin (SPEC §2 Deleting). [row] is the removed index row, so Undo and a failed
     * delete can put the photo back.
     */
    @Serializable
    @SerialName("delete")
    data class Delete(val path: String, val etag: String, val row: MediaEntity) : OutboxOperation
}
