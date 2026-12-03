/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.accounts

import android.content.Context
import com.nextcloud.photos.core.model.AccountId
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The per-account folders (SPEC §4.3): files/accounts/<id> (library database, offline files) and
 * cache/accounts/<id> (previews). Removing an account deletes both.
 */
@Singleton
class AccountStorage @Inject constructor(@param:ApplicationContext private val context: Context) : AccountCleanup {

    fun filesDir(id: AccountId): File = File(context.filesDir, "$ACCOUNTS/${id.value}")

    fun cacheDir(id: AccountId): File = File(context.cacheDir, "$ACCOUNTS/${id.value}")

    override suspend fun cleanUp(accountId: AccountId) {
        withContext(Dispatchers.IO) {
            filesDir(accountId).deleteRecursively()
            cacheDir(accountId).deleteRecursively()
        }
    }

    private companion object {
        const val ACCOUNTS = "accounts"
    }
}
