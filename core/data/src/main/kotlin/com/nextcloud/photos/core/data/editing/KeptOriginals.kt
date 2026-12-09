/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.editing

import com.nextcloud.photos.core.domain.editing.EditedFiles
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.FileVersion
import com.nextcloud.photos.core.network.FileVersionService
import com.nextcloud.photos.core.network.NetworkException
import javax.inject.Inject

/**
 * The original of a photo kept as a named file version before an edit replaces it (SPEC §7.16, as iOS
 * `FileVersions.keepOriginal`, docs/EDIT-FORMAT.md §6): Nextcloud never expires a named version, neither by age nor
 * when space runs out. The name is the same on every device and in every language, so both apps find it.
 */
class KeptOriginals @Inject constructor(private val versions: FileVersionService) {
    /**
     * Makes sure the original is kept before the file is replaced: the current version is named
     * [EditedFiles.ORIGINAL_LABEL] unless a version has that name already (the photo was edited into its file before:
     * the first original is the one to keep); a name the user gave it stays inside ours. False when the server lists
     * no version or does not keep the name (read back): then nothing may be replaced.
     */
    suspend fun keep(client: ClientCredentials, fileId: Long): Boolean {
        val all = try {
            versions.versions(client, fileId)
        } catch (e: NetworkException) {
            PhotosLog.d(TAG, "No versions", e)
            return false
        }
        if (all.any { EditedFiles.isOriginal(it.label) }) return true
        val current = all.firstOrNull() ?: return false
        val label = EditedFiles.originalLabel(current.label)
        return try {
            versions.setLabel(client, fileId, current.id, label)
            versions.versions(client, fileId).firstOrNull { it.id == current.id }?.label == label
        } catch (e: NetworkException) {
            PhotosLog.d(TAG, "Version not named", e)
            false
        }
    }

    /** The version kept as the original, if any. */
    suspend fun find(client: ClientCredentials, fileId: Long): FileVersion? =
        versions.versions(client, fileId).firstOrNull { EditedFiles.isOriginal(it.label) }

    /** The kept original becomes the file again; false when there is none. */
    suspend fun restore(client: ClientCredentials, fileId: Long): Boolean {
        val original = find(client, fileId) ?: return false
        versions.restore(client, fileId, original.id)
        return true
    }

    private companion object {
        const val TAG = "KeptOriginals"
    }
}
