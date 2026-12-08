/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.outbox

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeFileOperations
import com.nextcloud.photos.core.testing.FakeTagService
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class OutboxTest {
    private val files = FakeFileOperations()
    private val albums = FakeAlbumService()
    private val tags = FakeTagService()
    private val accounts = FakeAccountRepository()
    private val scheduled = mutableListOf<Long>()
    private var now = Instant.parse("2026-12-03T10:00:00Z")
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
        override fun instant(): Instant = now
    }
    private lateinit var databases: LibraryDatabases
    private lateinit var outbox: Outbox
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        outbox =
            Outbox(databases, AccountCredentialsProvider(accounts), files, albums, { scheduled += it }, clock, tags)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        databases.get(
            account.id,
        ).mediaDao().upsert(listOf(remotePhoto(1).toEntityForTest(), remotePhoto(2).toEntityForTest()))
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private val dao get() = databases.get(account.id).mediaDao()

    @Test
    fun favoriteIsShownAtOnceAndSent() = runTest {
        outbox.setFavorite(account.id, listOf(1), true)
        assertTrue(dao.get(1)!!.favorite)
        assertEquals(1, outbox.pendingCount(account.id).first())

        assertNull(outbox.run(account))
        assertEquals(listOf("/Photos/IMG_1.jpg" to true), files.favorites)
        assertEquals(0, outbox.pendingCount(account.id).first())
    }

    @Test
    fun offlineRetriesWithBackoff() = runTest {
        files.failure = NetworkException(NetworkFailure.UNREACHABLE)
        outbox.setFavorite(account.id, listOf(1), true)

        val next = outbox.run(account)
        assertNotNull(next)
        assertTrue(next!! > now.toEpochMilli())
        assertTrue(dao.get(1)!!.favorite)

        files.failure = null
        now = Instant.ofEpochMilli(next)
        assertNull(outbox.run(account))
        assertEquals(1, files.favorites.size)
    }

    @Test
    fun permanentFailureUndoesTheFavorite() = runTest {
        files.failure = NetworkException(NetworkFailure.OTHER, httpStatus = 403)
        outbox.setFavorite(account.id, listOf(1), true)
        outbox.run(account)
        assertFalse(dao.get(1)!!.favorite)
        assertEquals(0, outbox.pendingCount(account.id).first())
    }

    @Test
    fun deleteWaitsForTheUndoWindow() = runTest {
        val pending = outbox.delete(account.id, listOf(1))
        assertNull(dao.get(1))
        assertEquals(listOf(Outbox.UNDO_WINDOW_MS), scheduled)

        // Not due yet: nothing is sent.
        outbox.run(account)
        assertTrue(files.deletes.isEmpty())

        assertEquals(1, outbox.undo(pending))
        assertNotNull(dao.get(1))
        now = now.plusMillis(Outbox.UNDO_WINDOW_MS)
        outbox.run(account)
        assertTrue(files.deletes.isEmpty())
    }

    @Test
    fun deleteIsSentWithIfMatchAfterTheWindow() = runTest {
        val pending = outbox.delete(account.id, listOf(2))
        now = now.plusMillis(Outbox.UNDO_WINDOW_MS)
        outbox.run(account)
        assertEquals(listOf("/Photos/IMG_2.jpg" to "e2"), files.deletes)
        assertEquals(0, outbox.undo(pending))
    }

    @Test
    fun deleteOfAFileThatIsGoneIsDone() = runTest {
        files.failure = NetworkException(NetworkFailure.OTHER, httpStatus = 404)
        outbox.delete(account.id, listOf(1))
        now = now.plusMillis(Outbox.UNDO_WINDOW_MS)
        outbox.run(account)
        assertNull(dao.get(1))
        assertEquals(0, outbox.pendingCount(account.id).first())
    }

    @Test
    fun forbiddenDeleteBringsThePhotoBack() = runTest {
        files.failure = NetworkException(NetworkFailure.OTHER, httpStatus = 403)
        outbox.delete(account.id, listOf(1))
        now = now.plusMillis(Outbox.UNDO_WINDOW_MS)
        outbox.run(account)
        assertNotNull(dao.get(1))
    }
}
