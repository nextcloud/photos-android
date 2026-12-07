/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.media

import android.net.Uri
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaPaths
import com.nextcloud.photos.core.network.AuthenticatedHttpClients
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

/** HTTP access to an account's files for images and video (SPEC §5.4). */
@Singleton
class AccountHttp @Inject constructor(
    private val credentials: AccountCredentialsProvider,
    private val clients: AuthenticatedHttpClients,
) {
    /** The account's authenticated client: Basic auth for own logins, through the Files app for SSO accounts. */
    suspend fun client(account: Account): OkHttpClient = clients.client(credentials.credentials(account))

    /**
     * WebDAV URL of a file, for example …/remote.php/dav/files/alice/Photos/IMG_1.jpg; another user's photo in a shared
     * album is read through the album, …/remote.php/dav/photos/alice/sharedalbums/Lisbon%20(bob)/12-a.jpg (SH-3).
     */
    fun davUrl(account: Account, path: String): String {
        MediaPaths.davRootPath(path)?.let { return "${account.serverUrl}/remote.php/dav/${encode(it)}" }
        return "${account.serverUrl}/remote.php/dav/files/${Uri.encode(account.userId)}/${encode(path)}"
    }

    private fun encode(path: String) = path.split('/').filter { it.isNotEmpty() }.joinToString("/") { Uri.encode(it) }

    /** Preview of a photo as the Photos app serves it, also for photos in albums shared by others (iOS §5.5.1). */
    fun previewUrl(account: Account, fileId: Long, size: Int): String =
        "${account.serverUrl}/index.php/apps/photos/api/v1/preview/$fileId?x=$size&y=$size"

    /** Preview from the core endpoint, for servers or files the Photos app has none for. */
    fun corePreviewUrl(account: Account, fileId: Long, size: Int): String =
        "${account.serverUrl}/index.php/core/preview?fileId=$fileId&x=$size&y=$size&a=1"
}
