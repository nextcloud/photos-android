/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.search

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.SmartAlbum
import com.nextcloud.photos.core.model.SmartAlbumList
import com.nextcloud.photos.core.model.SmartCondition
import com.nextcloud.photos.core.model.SmartRule
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeSharedFileService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** Smart albums shared through `/.nextcloud-photos/smart-albums.json` (SR-5), merged with other devices' changes. */
@RunWith(AndroidJUnit4::class)
class SmartAlbumStoreTest {
    private val accounts = FakeAccountRepository()
    private val files = FakeSharedFileService()
    private val clock = Clock.fixed(Instant.ofEpochSecond(1_800_000_000), ZoneOffset.UTC)
    private val rule = SmartRule.All(listOf(SmartRule.Condition(SmartCondition.Place("Lisbon"))))
    private lateinit var store: SmartAlbumStore
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        store = SmartAlbumStore(AccountStorage(context), AccountCredentialsProvider(accounts), files, clock)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "smart", "Smart", OwnCredentials("smart", "pw")))
    }

    private fun onServer() = SmartAlbumList.decode(files.text(SmartAlbumList.PATH)!!)!!

    @Test
    fun aNewAlbumIsWrittenToTheSharedFile() = runTest {
        val album = store.create(account, "Lisbon", rule)
        assertEquals(listOf(album), onServer().live)
        assertEquals(listOf("Lisbon"), store.albums(account.id).first().map { it.name })
    }

    @Test
    fun anotherDevicesAlbumsAreMergedNotOverwritten() = runTest {
        val theirs = SmartAlbum.create("Porto", rule, 1_700_000_000.0, id = "ios")
        files.put(SmartAlbumList.PATH, SmartAlbumList(listOf(theirs)).encode())
        store.create(account, "Lisbon", rule)
        assertEquals(setOf("Porto", "Lisbon"), onServer().live.map { it.name }.toSet())

        // Another device writes between our read and our write: 412, read again, merge, write.
        files.beforeWrite = { path ->
            files.beforeWrite = {}
            val list = SmartAlbumList.decode(files.text(path)!!)!!
            files.put(path, list.upsert(SmartAlbum.create("Faro", rule, 1_700_000_100.0, id = "ios2")).encode())
        }
        store.create(account, "Évora", rule)
        assertEquals(setOf("Porto", "Lisbon", "Faro", "Évora"), onServer().live.map { it.name }.toSet())
    }

    @Test
    fun offlineChangesStayOnTheDeviceAndGoUpLater() = runTest {
        files.failure = NetworkException(NetworkFailure.UNREACHABLE, "offline")
        val album = store.create(account, "Lisbon", rule)
        store.rename(account, album.id, "Lisboa")
        assertEquals(listOf("Lisboa"), store.albums(account.id).first().map { it.name })
        files.failure = null
        store.refresh(account, force = true)
        assertEquals(listOf("Lisboa"), onServer().live.map { it.name })
        store.delete(account, album.id)
        assertTrue(onServer().live.isEmpty())
        assertTrue(onServer().albums.single().deleted)
    }
}
