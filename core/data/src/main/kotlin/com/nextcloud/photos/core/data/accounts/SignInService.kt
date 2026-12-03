/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.accounts

import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.ServerVersion
import com.nextcloud.photos.core.network.AccountService
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.sso.SsoAccount
import com.nextcloud.photos.core.network.sso.SsoAccounts
import javax.inject.Inject

/**
 * Turns credentials from Login Flow v2, a QR code or an nc://login link into an account: checks the server
 * version (Nextcloud 33+, SPEC §2) and the credentials, looks up the user id, then stores the account.
 */
interface SignInService {
    /** @throws NetworkException when the server is unreachable, too old or rejects the credentials */
    suspend fun signIn(serverUrl: String, loginName: String, appPassword: String): Account

    /** Single sign-on with an account of the Files app; fails with FILES_APP_TOO_OLD when it cannot forward SEARCH. */
    suspend fun signInWithFilesApp(account: SsoAccount): Account
}

class DefaultSignInService @Inject constructor(
    private val accountService: AccountService,
    private val repository: AccountRepository,
    private val features: ServerFeaturesRepository,
    private val ssoAccounts: SsoAccounts,
    private val managed: ManagedConfigurationRepository,
) : SignInService {
    override suspend fun signIn(serverUrl: String, loginName: String, appPassword: String): Account {
        val url = serverUrl.trimEnd('/')
        checkVersion(url)
        val credentials = ClientCredentials.Basic(
            serverUrl = url,
            userId = loginName,
            loginName = loginName,
            appPassword = appPassword,
        )
        val user = accountService.currentUser(credentials)
        val account = repository.add(
            NewAccount.Own(
                serverUrl = url,
                userId = user.userId,
                displayName = user.displayName,
                credentials = OwnCredentials(loginName = loginName, appPassword = appPassword),
            ),
        )
        // Feature detection at login (SPEC §5.2); a failure here is retried at the next app start.
        features.refresh(account, force = true)
        return account
    }

    override suspend fun signInWithFilesApp(account: SsoAccount): Account {
        checkVersion(account.serverUrl)
        if (!ssoAccounts.supportsPhotos(account.accountName)) {
            throw NetworkException(NetworkFailure.FILES_APP_TOO_OLD)
        }
        val user = accountService.currentUser(
            ClientCredentials.Sso(account.serverUrl, account.userId, account.accountName),
        )
        val added = repository.add(
            NewAccount.Sso(
                serverUrl = account.serverUrl,
                userId = user.userId,
                displayName = user.displayName,
                loginName = account.userId,
                ssoAccountName = account.accountName,
            ),
        )
        features.refresh(added, force = true)
        return added
    }

    private suspend fun checkVersion(serverUrl: String) {
        if (!managed.current().allowsServer(serverUrl)) {
            throw NetworkException(NetworkFailure.SERVER_NOT_ALLOWED)
        }
        val version = accountService.serverVersion(serverUrl)
        if (version < ServerVersion.MINIMUM) {
            throw NetworkException(NetworkFailure.UNSUPPORTED_VERSION, "Nextcloud $version")
        }
    }
}
