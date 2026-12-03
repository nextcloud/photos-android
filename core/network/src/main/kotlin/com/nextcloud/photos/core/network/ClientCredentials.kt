/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

/** What a client for one account needs. SSO accounts get their transport from the Files app (later PR). */
sealed interface ClientCredentials {
    val serverUrl: String
    val userId: String

    data class Basic(
        override val serverUrl: String,
        override val userId: String,
        val loginName: String,
        val appPassword: String,
    ) : ClientCredentials {
        override fun toString(): String = "Basic(serverUrl=$serverUrl, userId=$userId, loginName=$loginName)"
    }
}
