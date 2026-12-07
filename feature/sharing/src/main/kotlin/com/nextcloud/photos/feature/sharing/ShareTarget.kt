/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.sharing

import com.nextcloud.android.common.ui.network.auth.ServerCredentials
import com.nextcloud.photos.core.network.ClientCredentials

/**
 * "Share via Nextcloud" (SPEC §7.6 SH-7) uses the android-common share screen, which needs the Sharing app's API
 * (Nextcloud 36+). Servers with only files_sharing do not get it.
 */
object ShareTarget {
    /** The link copied for invited people: it opens the file in Nextcloud, for those who can see it. */
    fun internalLink(serverUrl: String, fileId: Long): String = "${serverUrl.trimEnd('/')}/index.php/f/$fileId"

    /** The share screen's source: the file id on the server. */
    fun sourceId(fileId: Long): String = fileId.toString()

    /**
     * The android-common client's login. SSO accounts have no password here: their requests go through the Files app
     * (the OkHttp client of the account drops the Authorization header).
     */
    fun serverCredentials(credentials: ClientCredentials): ServerCredentials = when (credentials) {
        is ClientCredentials.Basic ->
            ServerCredentials(credentials.serverUrl, credentials.loginName, credentials.appPassword)

        is ClientCredentials.Sso -> ServerCredentials(credentials.serverUrl, credentials.userId, "")
    }
}
