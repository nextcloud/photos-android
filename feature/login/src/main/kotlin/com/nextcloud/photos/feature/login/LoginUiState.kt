/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.login

import com.nextcloud.photos.core.model.Account

/** Credentials from a QR code or nc://login link, waiting for the user to confirm (SPEC §5.1). */
data class LoginConfirmation(val serverUrl: String, val loginName: String, val appPassword: String) {
    val serverHost: String get() = serverUrl.substringAfter("://").trimEnd('/')

    /** Plain http: the dialog warns that the password would be sent unencrypted. */
    val isInsecure: Boolean get() = serverUrl.startsWith("http://", ignoreCase = true)

    override fun toString(): String = "LoginConfirmation(serverUrl=$serverUrl, loginName=$loginName)"
}

enum class SignInError {
    UNREACHABLE,
    UNTRUSTED_CERTIFICATE,
    UNAUTHORIZED,
    MAINTENANCE,
    NOT_NEXTCLOUD,
    UNSUPPORTED_VERSION,
    INVALID_LINK,
    FILES_APP_TOO_OLD,
    SERVER_NOT_ALLOWED,
    OTHER,
}

data class LoginUiState(
    val confirmation: LoginConfirmation? = null,
    val signingIn: Boolean = false,
    val error: SignInError? = null,
    val scanning: Boolean = false,
    val signedIn: Account? = null,
    /** The Files app is installed: offer "Continue with an account from the Files app" (SSO). */
    val filesAppAvailable: Boolean = false,
    /** Set by the organisation (MDM): the login starts with this server and no other is accepted. */
    val managedServerUrl: String? = null,
)
