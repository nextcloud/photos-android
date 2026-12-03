/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.accounts

import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountKind
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import javax.inject.Inject

/** Credentials for network calls of an account: the stored app password, or the Files app account for SSO. */
class AccountCredentialsProvider @Inject constructor(private val repository: AccountRepository) {

    /** @throws NetworkException with [NetworkFailure.UNAUTHORIZED] when the account has no usable credentials */
    suspend fun credentials(account: Account): ClientCredentials = when (account.kind) {
        AccountKind.OWN -> {
            val own = repository.ownCredentials(account.id)
                ?: throw NetworkException(NetworkFailure.UNAUTHORIZED, "No stored password")
            ClientCredentials.Basic(
                serverUrl = account.serverUrl,
                userId = account.userId,
                loginName = own.loginName,
                appPassword = own.appPassword,
            )
        }

        AccountKind.SSO -> ClientCredentials.Sso(
            serverUrl = account.serverUrl,
            userId = account.userId,
            ssoAccountName = account.ssoAccountName
                ?: throw NetworkException(NetworkFailure.UNAUTHORIZED, "No Files app account"),
        )
    }
}
