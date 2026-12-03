/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/** Stable id of an account in this app; also names its library database and cache folders (SPEC §4.3). */
@JvmInline
value class AccountId(val value: String) {
    override fun toString(): String = value
}

/** How the app signs in to the server. */
enum class AccountKind {
    /** Own login through Login Flow v2; the app password is encrypted with a Keystore key. */
    OWN,

    /** Single sign-on through an account of the Nextcloud Files app; no password is stored. */
    SSO,
}

/**
 * A Nextcloud account the app is signed in to.
 *
 * @param serverUrl base URL without a trailing slash, for example https://cloud.example.com/nextcloud
 * @param userId the user id used in WebDAV paths (may differ from the login name)
 * @param loginName the name used for authentication
 * @param ssoAccountName name of the Files app account for [AccountKind.SSO], null otherwise
 */
data class Account(
    val id: AccountId,
    val kind: AccountKind,
    val serverUrl: String,
    val userId: String,
    val loginName: String,
    val displayName: String,
    val ssoAccountName: String? = null,
) {
    /** Host (and path) without scheme, for example cloud.example.com/nextcloud. */
    val serverHost: String
        get() = serverUrl.substringAfter("://")

    /** "user@cloud.example.com", as shown in the account chooser. */
    val label: String
        get() = "$loginName@$serverHost"
}
