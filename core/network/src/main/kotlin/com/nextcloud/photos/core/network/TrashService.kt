/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import com.nextcloud.android.lib.resources.files.DeleteTrashbinItemRemoteOperation
import com.nextcloud.android.lib.resources.files.ReadTrashbinItemsRemoteOperation
import com.nextcloud.android.lib.resources.files.RestoreTrashbinItemRemoteOperation
import com.nextcloud.photos.core.model.TrashedItem
import com.owncloud.android.lib.common.operations.RemoteOperationResult
import com.owncloud.android.lib.resources.trashbin.EmptyTrashbinRemoteOperation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The server's trash bin (SPEC §7.14, as iOS `PhotosAPI.trash`): `/remote.php/dav/trashbin/<user>/trash/`, on
 * android-library's NextcloudClient so it also works for SSO accounts (android-library#2237).
 */
interface TrashService {
    /** The files at the top of the trash bin with one of [mimeTypes], newest deletion first. */
    suspend fun list(credentials: ClientCredentials, mimeTypes: Set<String>): List<TrashedItem>

    /** Moves the item back where it was (the server picks another name when that one is taken). */
    suspend fun restore(credentials: ClientCredentials, trashName: String)

    suspend fun deletePermanently(credentials: ClientCredentials, trashName: String)

    /** Deletes everything in the trash bin for good, also what this app does not show. */
    suspend fun empty(credentials: ClientCredentials)
}

/** Path of the preview of a trashed file below the server URL (`/index.php/apps/files_trashbin/preview`). */
fun trashPreviewPath(fileId: Long, size: Int): String =
    "/index.php/apps/files_trashbin/preview?fileId=$fileId&x=$size&y=$size&a=1"

@Singleton
class LibraryTrashService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : TrashService {

    override suspend fun list(credentials: ClientCredentials, mimeTypes: Set<String>): List<TrashedItem> =
        run(credentials) { ReadTrashbinItemsRemoteOperation().execute(it).dataOrThrow() }
            .filter { !it.isFolder && it.mimeType in mimeTypes }
            .map { item ->
                TrashedItem(
                    trashName = item.trashName,
                    fileId = item.fileId,
                    originalName = item.originalName,
                    originalLocation = item.originalLocation.trimStart('/'),
                    deletedAt = item.deletionTime,
                    mimeType = item.mimeType.orEmpty(),
                    size = item.size ?: 0,
                    hasPreview = item.hasPreview != false,
                )
            }

    override suspend fun restore(credentials: ClientCredentials, trashName: String) {
        run(credentials) { RestoreTrashbinItemRemoteOperation(trashName).execute(it).orThrow() }
    }

    override suspend fun deletePermanently(credentials: ClientCredentials, trashName: String) {
        run(credentials) { DeleteTrashbinItemRemoteOperation(trashName).execute(it).orThrow() }
    }

    override suspend fun empty(credentials: ClientCredentials) {
        run(credentials) { EmptyTrashbinRemoteOperation().execute(it).orThrow() }
    }

    private suspend fun <T> run(
        credentials: ClientCredentials,
        block: (com.nextcloud.common.NextcloudClient) -> T,
    ): T = certificates.retrying {
        withContext(Dispatchers.IO) {
            @Suppress("DEPRECATION")
            block(clients.nextcloudClient(credentials))
        }
    }

    private fun RemoteOperationResult<*>.orThrow() {
        if (!isSuccess) throw toNetworkException()
    }
}
