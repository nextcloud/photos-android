/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

/** In-memory [AccountRepository] for ViewModel and UI tests. */
class FakeAccountRepository(initial: List<Account> = emptyList()) : AccountRepository {
    private val all = MutableStateFlow(initial)
    private val currentId = MutableStateFlow(initial.firstOrNull()?.id)
    private val passwords = mutableMapOf<AccountId, OwnCredentials>()
    val removed = mutableListOf<AccountId>()

    override val accounts: Flow<List<Account>> = all

    override val currentAccount: Flow<Account?> = combine(all, currentId) { accounts, id ->
        accounts.firstOrNull { it.id == id } ?: accounts.firstOrNull()
    }

    override suspend fun add(newAccount: NewAccount): Account {
        val existing = all.value.firstOrNull { it.serverUrl == newAccount.serverUrl && it.userId == newAccount.userId }
        val id = existing?.id ?: AccountId("account-${all.value.size + 1}")
        val account = when (newAccount) {
            is NewAccount.Own -> {
                passwords[id] = newAccount.credentials
                Account(
                    id,
                    AccountKind.OWN,
                    newAccount.serverUrl,
                    newAccount.userId,
                    newAccount.credentials.loginName,
                    newAccount.displayName,
                )
            }

            is NewAccount.Sso -> Account(
                id,
                AccountKind.SSO,
                newAccount.serverUrl,
                newAccount.userId,
                newAccount.loginName,
                newAccount.displayName,
                newAccount.ssoAccountName,
            )
        }
        all.value = all.value.filterNot { it.id == id } + account
        currentId.value = id
        return account
    }

    override suspend fun get(id: AccountId): Account? = all.value.firstOrNull { it.id == id }

    override suspend fun setCurrent(id: AccountId) {
        currentId.value = id
    }

    override suspend fun ownCredentials(id: AccountId): OwnCredentials? = passwords[id]

    override suspend fun remove(id: AccountId) {
        removed += id
        passwords -= id
        all.value = all.value.filterNot { it.id == id }
        if (currentId.value == id) currentId.value = all.value.firstOrNull()?.id
    }
}

/** An own-login account for tests. */
fun testAccount(index: Int = 1, server: String = "https://cloud.example.com") = Account(
    id = AccountId("account-$index"),
    kind = AccountKind.OWN,
    serverUrl = server,
    userId = "user$index",
    loginName = "user$index",
    displayName = "User $index",
)
