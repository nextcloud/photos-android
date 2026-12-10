/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.tags

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.CullingCommand
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.CullingMark
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.tags.RemoteTag
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeFileOperations
import com.nextcloud.photos.core.testing.FakeTagService
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/** Ratings and flags as collaborative system tags through the outbox (SPEC §7.8, as iOS `CullingStoreTests`). */
@RunWith(AndroidJUnit4::class)
class CullingRepositoryTest {
    private val service = FakeTagService()
    private val accounts = FakeAccountRepository()
    private val clock = Clock.fixed(Instant.parse("2026-12-10T10:00:00Z"), ZoneId.of("UTC"))
    private val serverFeatures = MutableStateFlow(ServerFeatures("33.0.0", systemTags = true))
    private val features = object : ServerFeaturesRepository {
        override fun observe(id: AccountId): Flow<ServerFeatures?> = serverFeatures

        override suspend fun refresh(account: Account, force: Boolean): Result<ServerFeatures> =
            Result.success(serverFeatures.value)
    }
    private lateinit var databases: LibraryDatabases
    private lateinit var outbox: Outbox
    private lateinit var culling: CullingRepository
    private lateinit var tags: TagRepository
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        val credentials = AccountCredentialsProvider(accounts)
        outbox = Outbox(databases, credentials, FakeFileOperations(), FakeAlbumService(), { }, clock, service)
        culling = CullingRepository(databases, credentials, service, outbox, features)
        tags = TagRepository(databases, credentials, service, outbox, clock)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        databases.get(account.id).mediaDao().upsert(
            listOf(1L, 2L, 3L).map { remotePhoto(it, path = "/Photos/IMG_$it.jpg").toEntityForTest() },
        )
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    @Test
    fun ratingCreatesTheTagsOnceAndReachesTheServer() = runTest {
        culling.apply(account, CullingCommand.Rate(3), listOf(1, 2))
        culling.apply(account, CullingCommand.Flag(CullingFlag.PICK), listOf(1))

        // At once on the device.
        assertEquals(
            mapOf(1L to CullingMark(3, CullingFlag.PICK), 2L to CullingMark(3)),
            culling.marks(account.id).first(),
        )
        outbox.run(account)
        val stars = service.tags.values.single { it.name == "★★★" }
        val pick = service.tags.values.single { it.name == "Pick" }
        assertEquals(setOf(1L, 2L), service.members[stars.id])
        assertEquals(setOf(1L), service.members[pick.id])
        assertEquals(1, service.requests.count { it == "create ★★★" })
    }

    @Test
    fun onlyTheTagsThatDifferChangeAndOneRatingStays() = runTest {
        service.put(RemoteTag(10, "★"), remotePhoto(1))
        service.put(RemoteTag(11, "★★★★"), remotePhoto(1))
        service.put(RemoteTag(12, "pick"), remotePhoto(1))
        tags.refreshMembers(account)
        // Two ratings (two devices at once): the higher one counts; "pick" of another case is Pick.
        assertEquals(CullingMark(4, CullingFlag.PICK), culling.marksOf(account.id, listOf(1L))[1L])

        val before = culling.apply(account, CullingCommand.Rate(4), listOf(1))
        outbox.run(account)

        assertEquals(CullingMark(4, CullingFlag.PICK), before[1L])
        assertEquals(emptySet<Long>(), service.members[10L].orEmpty())
        assertEquals(setOf(1L), service.members[11L])
        // The flag was not touched and no tag was created: the existing "pick" is reused.
        assertEquals(setOf(1L), service.members[12L])
        assertTrue(service.requests.none { it.startsWith("create") })
    }

    @Test
    fun undoGivesBackTheMarksBefore() = runTest {
        culling.apply(account, CullingCommand.Rate(2), listOf(3))
        val before = culling.apply(account, CullingCommand.Flag(CullingFlag.REJECT), listOf(3))

        culling.setMarks(account, before, listOf(3))

        assertEquals(mapOf(3L to CullingMark(2)), culling.marks(account.id).first())
    }

    @Test
    fun withoutTagsOrConnectionItSaysWhy() = runTest {
        service.failure = NetworkFailure.UNREACHABLE
        assertReason(CullingException.Reason.NEEDS_CONNECTION) {
            culling.apply(account, CullingCommand.Rate(5), listOf(1))
        }
        service.failure = null
        service.refuseCreate = true
        try {
            culling.apply(account, CullingCommand.Flag(CullingFlag.REJECT), listOf(1))
            fail("Expected CullingException")
        } catch (e: CullingException) {
            assertEquals(CullingException.Reason.CANNOT_CREATE_TAGS, e.reason)
            assertEquals(listOf("Rejected"), e.names)
        }
        serverFeatures.value = ServerFeatures("33.0.0", systemTags = false)
        assertReason(CullingException.Reason.UNAVAILABLE) { culling.apply(account, CullingCommand.Rate(1), listOf(1)) }
        assertTrue(culling.marks(account.id).first().isEmpty())
    }

    private suspend fun assertReason(reason: CullingException.Reason, block: suspend () -> Unit) {
        try {
            block()
            fail("Expected $reason")
        } catch (e: CullingException) {
            assertEquals(reason, e.reason)
        }
    }
}
