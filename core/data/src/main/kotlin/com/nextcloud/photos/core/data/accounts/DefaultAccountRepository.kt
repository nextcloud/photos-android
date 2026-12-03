/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.accounts

import com.nextcloud.photos.core.data.security.SealedSecret
import com.nextcloud.photos.core.data.security.SecretCipher
import com.nextcloud.photos.core.database.accounts.AccountDao
import com.nextcloud.photos.core.database.accounts.AccountEntity
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultAccountRepository @Inject constructor(
    private val dao: AccountDao,
    private val cipher: SecretCipher,
    private val currentStore: CurrentAccountStore,
    private val cleanups: Set<@JvmSuppressWildcards AccountCleanup>,
    private val clock: Clock,
) : AccountRepository {

    override val accounts: Flow<List<Account>> = dao.observeAll().map { rows -> rows.map { it.toAccount() } }

    override val currentAccount: Flow<Account?> = combine(accounts, currentStore.currentId) { all, currentId ->
        all.firstOrNull { it.id.value == currentId } ?: all.firstOrNull()
    }.distinctUntilChanged()

    override suspend fun add(newAccount: NewAccount): Account {
        val serverUrl = newAccount.serverUrl.trimEnd('/')
        val existing = dao.find(serverUrl, newAccount.userId)
        val id = existing?.id ?: UUID.randomUUID().toString()
        val entity = when (newAccount) {
            is NewAccount.Own -> {
                val alias = keystoreAlias(id)
                val sealed = cipher.encrypt(alias, newAccount.credentials.appPassword.toByteArray(Charsets.UTF_8))
                baseEntity(id, newAccount, existing).copy(
                    kind = AccountKind.OWN.name,
                    loginName = newAccount.credentials.loginName,
                    ssoAccountName = null,
                    keystoreAlias = alias,
                    passwordCiphertext = sealed.ciphertext,
                    passwordIv = sealed.iv,
                )
            }

            is NewAccount.Sso -> {
                existing?.keystoreAlias?.let(cipher::deleteKey)
                baseEntity(id, newAccount, existing).copy(
                    kind = AccountKind.SSO.name,
                    loginName = newAccount.loginName,
                    ssoAccountName = newAccount.ssoAccountName,
                )
            }
        }
        dao.upsert(entity)
        currentStore.setCurrentId(id)
        return entity.toAccount()
    }

    override suspend fun get(id: AccountId): Account? = dao.get(id.value)?.toAccount()

    override suspend fun setCurrent(id: AccountId) {
        if (dao.get(id.value) != null) currentStore.setCurrentId(id.value)
    }

    override suspend fun ownCredentials(id: AccountId): OwnCredentials? {
        val row = dao.get(id.value)?.takeIf { it.kind == AccountKind.OWN.name } ?: return null
        val alias = row.keystoreAlias ?: return null
        val sealed = row.sealedPassword() ?: return null
        val password = cipher.decrypt(alias, sealed)
        return OwnCredentials(loginName = row.loginName, appPassword = password.toString(Charsets.UTF_8))
    }

    override suspend fun remove(id: AccountId) {
        val row = dao.get(id.value) ?: return
        cleanups.forEach { it.cleanUp(id) }
        row.keystoreAlias?.let(cipher::deleteKey)
        dao.delete(id.value)
        if (currentStore.currentId.first() == id.value) {
            currentStore.setCurrentId(dao.getAll().firstOrNull()?.id)
        }
    }

    private fun baseEntity(id: String, newAccount: NewAccount, existing: AccountEntity?) = AccountEntity(
        id = id,
        kind = "",
        serverUrl = newAccount.serverUrl.trimEnd('/'),
        userId = newAccount.userId,
        loginName = "",
        displayName = newAccount.displayName,
        ssoAccountName = null,
        keystoreAlias = null,
        passwordCiphertext = null,
        passwordIv = null,
        serverFeatures = existing?.serverFeatures,
        featuresCheckedAt = existing?.featuresCheckedAt,
        createdAt = existing?.createdAt ?: clock.millis(),
        lastSyncAt = existing?.lastSyncAt,
    )

    private companion object {
        fun keystoreAlias(id: String) = "account-password-$id"
    }
}

private fun AccountEntity.sealedPassword(): SealedSecret? {
    val iv = passwordIv
    val ciphertext = passwordCiphertext
    return if (iv != null && ciphertext != null) SealedSecret(iv = iv, ciphertext = ciphertext) else null
}

internal fun AccountEntity.toAccount() = Account(
    id = AccountId(id),
    kind = AccountKind.valueOf(kind),
    serverUrl = serverUrl,
    userId = userId,
    loginName = loginName,
    displayName = displayName,
    ssoAccountName = ssoAccountName,
)
