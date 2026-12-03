/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.accounts

import androidx.room.Database
import androidx.room.RoomDatabase

/** App-wide database of accounts. Each account's library lives in its own database (SPEC §4.3, §5.3). */
@Database(entities = [AccountEntity::class], version = 1, exportSchema = true)
abstract class AccountsDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao

    companion object {
        const val NAME = "accounts.db"
    }
}
