/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.accounts

import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import kotlinx.coroutines.flow.Flow

/** Credentials of an own-login account, decrypted on demand and never cached in memory longer than needed. */
data class OwnCredentials(val loginName: String, val appPassword: String) {
    override fun toString(): String = "OwnCredentials(loginName=$loginName, appPassword=***)"
}

/** What a sign-in produced, before it becomes an [Account]. */
sealed interface NewAccount {
    val serverUrl: String
    val userId: String
    val displayName: String

    data class Own(
        override val serverUrl: String,
        override val userId: String,
        override val displayName: String,
        val credentials: OwnCredentials,
    ) : NewAccount

    data class Sso(
        override val serverUrl: String,
        override val userId: String,
        override val displayName: String,
        val loginName: String,
        val ssoAccountName: String,
    ) : NewAccount
}

interface AccountRepository {
    /** All accounts, oldest first. */
    val accounts: Flow<List<Account>>

    /** The account the UI shows; null when signed out of all accounts. */
    val currentAccount: Flow<Account?>

    /**
     * Adds the account and makes it current. Signing in again to an existing account (same server and user)
     * replaces its credentials and keeps its id, so its library is kept.
     */
    suspend fun add(newAccount: NewAccount): Account

    suspend fun get(id: AccountId): Account?

    suspend fun setCurrent(id: AccountId)

    /** Decrypted credentials of an own-login account; null for SSO accounts and unknown ids. */
    suspend fun ownCredentials(id: AccountId): OwnCredentials?

    /** Removes the account and everything stored for it (SPEC §4.3); the next account becomes current. */
    suspend fun remove(id: AccountId)
}
