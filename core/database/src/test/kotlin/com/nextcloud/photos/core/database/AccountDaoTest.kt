/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.database.accounts.AccountEntity
import com.nextcloud.photos.core.database.accounts.AccountsDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountDaoTest {
    private lateinit var database: AccountsDatabase

    @Before
    fun setUp() {
        database =
            Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AccountsDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun findsByServerAndUser() = runTest {
        val dao = database.accountDao()
        dao.upsert(entity("1", "https://a.example.com", "alice"))
        dao.upsert(entity("2", "https://b.example.com", "alice"))

        assertEquals("2", dao.find("https://b.example.com", "alice")?.id)
        assertNull(dao.find("https://c.example.com", "alice"))
    }

    @Test
    fun storesServerFeatures() = runTest {
        val dao = database.accountDao()
        dao.upsert(entity("1", "https://a.example.com", "alice"))
        dao.updateServerFeatures("1", "{}", checkedAt = 42)

        assertEquals(42L, dao.get("1")?.featuresCheckedAt)
        dao.delete("1")
        assertEquals(0, dao.getAll().size)
    }

    private fun entity(id: String, server: String, user: String) = AccountEntity(
        id = id,
        kind = "OWN",
        serverUrl = server,
        userId = user,
        loginName = user,
        displayName = user,
        ssoAccountName = null,
        keystoreAlias = null,
        passwordCiphertext = null,
        passwordIv = null,
        serverFeatures = null,
        featuresCheckedAt = null,
        createdAt = 0,
        lastSyncAt = null,
    )
}
