/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.family

import com.nextcloud.android.lib.resources.photos.folders.ReadPhotoFolderRemoteOperation
import com.nextcloud.photos.core.domain.family.FolderShare
import com.nextcloud.photos.core.domain.family.SharedFolders
import com.nextcloud.photos.core.domain.family.TopLevelFolder
import com.nextcloud.photos.core.model.SharedFolder
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.dataOrThrow
import com.owncloud.android.lib.resources.shares.GetSharesRemoteOperation
import com.owncloud.android.lib.resources.shares.OCShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Where a family library can live (SPEC §8, as iOS §16.7.2 `writableSharedFolders`). */
interface SharedFolderService {
    /**
     * Folders shared with or by the user that the user can add files to: the top level of the user's files (a
     * PROPFIND with `oc:permissions`, `nc:mount-type`, `oc:share-types`), received folder shares wherever they were
     * moved and the user's own folders shared with people, groups or Teams (`GET …/shares`). A server without the
     * sharing app answers the share listings with an error; the top level still tells.
     */
    suspend fun writableSharedFolders(credentials: ClientCredentials): List<SharedFolder>
}

@Singleton
class LibrarySharedFolderService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : SharedFolderService {
    override suspend fun writableSharedFolders(credentials: ClientCredentials): List<SharedFolder> =
        certificates.retrying {
            withContext(Dispatchers.IO) {
                coroutineScope {
                    val received = async { shares(credentials, sharedWithMe = true) }
                    val own = async { shares(credentials, sharedWithMe = false) }
                    val root = ReadPhotoFolderRemoteOperation("/").execute(clients.nextcloudClient(credentials))
                        .dataOrThrow()
                    val folders = root.subfolders.map {
                        TopLevelFolder(
                            path = it.remotePath,
                            permissions = it.permissions.orEmpty(),
                            mountType = it.mountType.orEmpty(),
                            shareTypes = it.shareTypes,
                            ownerDisplayName = it.ownerDisplayName.orEmpty(),
                        )
                    }
                    SharedFolders.combine(folders, received.await(), own.await())
                }
            }
        }

    private fun shares(credentials: ClientCredentials, sharedWithMe: Boolean): List<FolderShare> {
        @Suppress("DEPRECATION")
        val result = GetSharesRemoteOperation(sharedWithMe).execute(clients.ownCloudClient(credentials))
        if (!result.isSuccess) return emptyList()
        return result.resultData.orEmpty().map { it.toFolderShare() }
    }

    private fun OCShare.toFolderShare() = FolderShare(
        path = path.orEmpty(),
        isFolder = isFolder,
        shareType = shareType?.value ?: -1,
        permissions = permissions,
        ownerDisplayName = ownerDisplayName.orEmpty(),
        shareWith = shareWith.orEmpty(),
        shareWithDisplayName = sharedWithDisplayName.orEmpty(),
    )
}
