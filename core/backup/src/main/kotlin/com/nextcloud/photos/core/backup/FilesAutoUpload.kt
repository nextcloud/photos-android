/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Intent
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.domain.backup.FilesFolderLayout
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.DateSubfolders
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.PhotosConfigService
import com.nextcloud.photos.core.network.sso.SsoAccounts
import javax.inject.Inject

/**
 * A folder the Files app's auto upload has uploaded to, found on the server.
 *
 * @param name the device folder name it belongs to ("Camera")
 * @param remotePath "/InstantUpload/Camera"
 * @param dateSubfolders the layout guessed from its subfolders ([FilesFolderLayout])
 */
data class FilesAutoUploadFolder(val name: String, val remotePath: String, val dateSubfolders: DateSubfolders)

/**
 * Finds the Files app's existing auto upload, read only (SPEC §7.18.2, §7.18.4 layer 2). The Files app's settings
 * and database are not readable by other apps (its provider refuses `synced_folders` to other callers), so the
 * server is the source of truth: Files' default remote folder `/InstantUpload/<device folder name>` is looked up for
 * each device folder. A folder the user moved elsewhere in Files is not found; the user can choose it in the folder's
 * settings. Nothing is written, neither on the server nor in Files.
 */
interface FilesAutoUploadDetector {
    /** Whether the Files app is installed (its auto upload may be on for this phone). */
    fun filesAppInstalled(): Boolean

    /** Opens the Files app, so the user can turn its auto upload off; null when it is not installed. */
    fun filesAppIntent(): Intent?

    /** The Files auto upload folders on [account]'s server for the device folders named [names]. */
    suspend fun detect(account: Account, names: Collection<String>): List<FilesAutoUploadFolder>
}

/** The server's folders, for choosing a backup folder's remote folder. */
fun interface ServerFolders {
    /** Subfolders of [path] ("/" is the user's files root), sorted by name. */
    suspend fun subfolders(account: Account, path: String): List<String>
}

class PhotosConfigServerFolders @Inject constructor(
    private val credentials: AccountCredentialsProvider,
    private val config: PhotosConfigService,
) : ServerFolders {
    override suspend fun subfolders(account: Account, path: String): List<String> =
        config.listFolders(credentials.credentials(account), path)
}

class ServerFilesAutoUploadDetector @Inject constructor(
    private val sso: SsoAccounts,
    private val credentials: AccountCredentialsProvider,
    private val config: PhotosConfigService,
) : FilesAutoUploadDetector {

    override fun filesAppInstalled(): Boolean = sso.isAvailable()

    override fun filesAppIntent(): Intent? = sso.filesAppLaunchIntent()

    override suspend fun detect(account: Account, names: Collection<String>): List<FilesAutoUploadFolder> {
        if (names.isEmpty()) return emptyList()
        val clientCredentials = credentials.credentials(account)
        val list: suspend (String) -> List<String> = { path ->
            try {
                config.listFolders(clientCredentials, path).map { it.substringAfterLast('/') }
            } catch (e: NetworkException) {
                if (e.httpStatus == HTTP_NOT_FOUND) emptyList() else throw e
            }
        }
        val onServer = list(BackupFolder.FILES_INSTANT_UPLOAD).toSet()
        return names.distinct().filter { it in onServer }.map { name ->
            val remotePath = BackupFolder.defaultRemotePath(name)
            FilesAutoUploadFolder(name, remotePath, FilesFolderLayout.guess(remotePath, list))
        }
    }

    private companion object {
        const val HTTP_NOT_FOUND = 404
    }
}
