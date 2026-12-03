/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.accounts

import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.RemoteWipeService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/** What happened when the server rejected an account's credentials. */
enum class UnauthorizedOutcome {
    /** The server asked for a remote wipe: the account and its data are gone. */
    WIPED,

    /** The app password was revoked or the user changed: the user has to log in again. */
    NEEDS_LOGIN,
}

/**
 * Handles rejected credentials (as iOS §5.1): checks for a remote wipe and then purges the account and confirms the
 * wipe, otherwise marks the account as needing a new login. Called at login and whenever a request gets a 401.
 */
@Singleton
class AccountHealth @Inject constructor(
    private val repository: AccountRepository,
    private val credentialsProvider: AccountCredentialsProvider,
    private val remoteWipe: RemoteWipeService,
) {
    private val _needsLogin = MutableStateFlow<Set<AccountId>>(emptySet())

    /** Accounts whose credentials the server rejected; the UI offers "Log in again" and "Remove". */
    val needsLogin: StateFlow<Set<AccountId>> = _needsLogin.asStateFlow()

    suspend fun onUnauthorized(account: Account): UnauthorizedOutcome {
        val credentials = runCatching {
            credentialsProvider.credentials(account)
        }.getOrNull() as? ClientCredentials.Basic
        if (credentials != null && remoteWipe.isWipeRequested(credentials)) {
            repository.remove(account.id)
            remoteWipe.confirmWipe(credentials)
            _needsLogin.update { it - account.id }
            return UnauthorizedOutcome.WIPED
        }
        _needsLogin.update { it + account.id }
        return UnauthorizedOutcome.NEEDS_LOGIN
    }

    /** Runs [block]; a 401 goes through [onUnauthorized] before the exception is rethrown. */
    suspend fun <T> guard(account: Account, block: suspend () -> T): T = try {
        block().also { _needsLogin.update { it - account.id } }
    } catch (e: NetworkException) {
        if (e.failure == NetworkFailure.UNAUTHORIZED) onUnauthorized(account)
        throw e
    }

    fun clear(id: AccountId) = _needsLogin.update { it - id }
}
