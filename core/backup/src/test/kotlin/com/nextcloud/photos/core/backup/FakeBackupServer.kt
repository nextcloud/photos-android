/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Intent
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.DateSubfolders
import com.nextcloud.photos.core.model.ServerMediaFile
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.backup.BackupLookupService

/**
 * A user's files on a server, in memory, as duplicate protection reads them: folder listings and the time SEARCH over
 * the whole home. Also the Files app detection, which finds `/InstantUpload/<name>` folders here.
 */
class FakeBackupServer :
    BackupLookupService,
    FilesAutoUploadDetector {
    val files = mutableListOf<ServerMediaFile>()
    var folderReads = 0
        private set
    var searches = 0
        private set

    /** When set, every request fails as an unreachable server would. */
    var offline = false

    /** The date layout the Files app's folders have here. */
    var filesLayout = DateSubfolders.NONE
    private var nextId = 1L

    /** A file as an upload with `X-OC-MTime: [lastModified]` leaves it. */
    @Suppress("LongParameterList")
    fun put(
        path: String,
        size: Long,
        lastModified: Long,
        originalDateTime: Long? = lastModified,
        checksums: List<String> = emptyList(),
        mimeType: String = "image/jpeg",
    ): ServerMediaFile = ServerMediaFile(
        fileId = nextId++,
        path = path,
        mimeType = mimeType,
        size = size,
        etag = "etag$nextId",
        lastModified = lastModified,
        originalDateTime = originalDateTime,
        checksums = checksums,
    ).also { files += it }

    override suspend fun folder(credentials: ClientCredentials, folder: String): List<ServerMediaFile>? {
        check()
        folderReads++
        val prefix = folder.trimEnd('/') + "/"
        val inside = files.filter { it.path.startsWith(prefix) }
        return inside.filter { '/' !in it.path.removePrefix(prefix) }.takeIf { inside.isNotEmpty() }
    }

    override suspend fun byTime(credentials: ClientCredentials, from: Long, to: Long): List<ServerMediaFile> {
        check()
        searches++
        return files.filter { file ->
            listOfNotNull(file.originalDateTime, file.lastModified).any { it in from..to }
        }
    }

    override fun filesAppInstalled() = true

    override fun filesAppIntent(): Intent? = null

    override suspend fun detect(account: Account, names: Collection<String>): List<FilesAutoUploadFolder> {
        check()
        return names.distinct().map { BackupFolder.defaultRemotePath(it) }
            .filter { folder -> files.any { it.path.startsWith("$folder/") } }
            .map { FilesAutoUploadFolder(it.substringAfterLast('/'), it, filesLayout) }
    }

    private fun check() {
        if (offline) throw NetworkException(NetworkFailure.UNREACHABLE, "offline")
    }
}
