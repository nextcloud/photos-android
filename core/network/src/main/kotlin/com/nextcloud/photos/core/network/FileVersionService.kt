/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import com.nextcloud.android.lib.resources.files.versions.ReadLabeledFileVersionsRemoteOperation
import com.nextcloud.android.lib.resources.files.versions.SetFileVersionLabelRemoteOperation
import com.owncloud.android.lib.resources.files.RestoreFileVersionRemoteOperation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** One version of a file: its id (a Unix time, as the server names it) and its name, if any. */
data class FileVersion(val id: String, val label: String?)

/**
 * Nextcloud's file versions (`files_versions`), as far as "Apply edits to the file" needs them (SPEC §7.16, as iOS
 * `FileVersions`, docs/EDIT-FORMAT.md §6): the versions with their names, naming one, and restoring one
 * (android-library `ReadLabeledFileVersionsRemoteOperation`, `SetFileVersionLabelRemoteOperation`).
 */
interface FileVersionService {
    /** Every version of the file, the current one included, newest first. Fails when the server keeps none. */
    suspend fun versions(credentials: ClientCredentials, fileId: Long): List<FileVersion>

    /** Names the version [versionId] of the file. */
    suspend fun setLabel(credentials: ClientCredentials, fileId: Long, versionId: String, label: String)

    /** Puts the version [versionId] back as the file's content (the current content becomes a version). */
    suspend fun restore(credentials: ClientCredentials, fileId: Long, versionId: String)
}

@Singleton
class LibraryFileVersionService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : FileVersionService {
    override suspend fun versions(credentials: ClientCredentials, fileId: Long): List<FileVersion> =
        certificates.retrying {
            withContext(Dispatchers.IO) {
                val result = ReadLabeledFileVersionsRemoteOperation(
                    fileId,
                ).execute(clients.nextcloudClient(credentials))
                if (!result.isSuccess) throw result.toNetworkException()
                result.resultData.orEmpty().map { FileVersion(it.id, it.label) }
            }
        }

    override suspend fun setLabel(credentials: ClientCredentials, fileId: Long, versionId: String, label: String) =
        certificates.retrying {
            withContext(Dispatchers.IO) {
                val result = SetFileVersionLabelRemoteOperation(fileId, versionId, label)
                    .execute(clients.nextcloudClient(credentials))
                if (!result.isSuccess) throw result.toNetworkException()
            }
        }

    override suspend fun restore(credentials: ClientCredentials, fileId: Long, versionId: String) =
        certificates.retrying {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                val result = RestoreFileVersionRemoteOperation(fileId, versionId)
                    .execute(clients.ownCloudClient(credentials))
                if (!result.isSuccess) throw result.toNetworkException()
            }
        }
}
