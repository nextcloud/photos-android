/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.insights

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.toEntity
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.data.tags.CullingRepository
import com.nextcloud.photos.core.database.library.CaptureCamera
import com.nextcloud.photos.core.database.library.MediaCaptureEntity
import com.nextcloud.photos.core.database.library.TagEntity
import com.nextcloud.photos.core.database.library.TagMemberEntity
import com.nextcloud.photos.core.domain.insights.InsightsBar
import com.nextcloud.photos.core.domain.insights.InsightsFilter
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeFileOperations
import com.nextcloud.photos.core.testing.FakeTagService
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneOffset

/** Insights from the index's camera data and the ratings (SPEC §7.8, as iOS `InsightsStoreTests`). */
@RunWith(AndroidJUnit4::class)
class InsightsRepositoryTest {
    private val accounts = FakeAccountRepository()
    private val zone = ZoneOffset.UTC
    private lateinit var databases: LibraryDatabases
    private lateinit var insights: InsightsRepository
    private lateinit var library: LibraryRepository
    private lateinit var account: Account

    private val nikon = CaptureCamera("Nikon D700", null, 35.0, null, 2.0, 125, 1.0 / 1000)
    private val canon = CaptureCamera("Canon EOS 6D", "EF50mm f/1.8 STM", 50.0, null, 1.8, 100, 1.0 / 250)

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        val credentials = AccountCredentialsProvider(accounts)
        val tags = FakeTagService()
        val outbox =
            Outbox(databases, credentials, FakeFileOperations(), FakeAlbumService(), { }, Clock.systemUTC(), tags)
        val features = object : ServerFeaturesRepository {
            override fun observe(id: AccountId): Flow<ServerFeatures?> =
                flowOf(ServerFeatures("33.0.0", systemTags = true))

            override suspend fun refresh(account: Account, force: Boolean) = Result.success(ServerFeatures("33.0.0"))
        }
        insights = InsightsRepository(databases, CullingRepository(databases, credentials, tags, outbox, features))
        library = LibraryRepository(databases)
        account = accounts.add(
            com.nextcloud.photos.core.data.accounts.NewAccount.Own(
                "https://cloud.example.com",
                "alice",
                "Alice",
                com.nextcloud.photos.core.data.accounts.OwnCredentials("alice", "pw"),
            ),
        )
        val db = databases.get(account.id)
        db.mediaDao().upsert(
            (1L..5L).map {
                remotePhoto(it, time = 1_700_000_000L + it, path = "/Photos/IMG_$it.jpg").toEntityForTest()
            } +
                remotePhoto(6, path = "/.archive/IMG_6.jpg").toEntity("/.archive", generation = 0),
        )
        // Three Nikon photos at 5 in the morning, two Canon at 9; photo 5 is not read yet.
        db.mediaCaptureDao().store(
            listOf(
                capture(1, nikon, hour = 5),
                capture(2, nikon, hour = 5),
                capture(3, canon, hour = 9),
                capture(4, canon, hour = 9),
                MediaCaptureEntity(5, "e5", null, null),
                capture(6, nikon, hour = 5),
            ),
        )
        // Photo 3 is picked: a keeper of the Canon lens.
        db.tagDao().upsert(listOf(TagEntity(1, "Pick", true, true, true, null, 1, null)))
        db.tagDao().addMembers(listOf(TagMemberEntity(1, 3)))
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private fun capture(fileId: Long, camera: CaptureCamera, hour: Int) = MediaCaptureEntity(
        fileId = fileId,
        etag = "e$fileId",
        localTime = LocalDateTime.of(2024, 6, 14, hour, 30).toEpochSecond(ZoneOffset.UTC),
        captureOffset = null,
        camera = camera,
        facts = true,
    )

    @Test
    fun theSummaryCountsTheLibrarysPhotos() = runTest {
        val state = insights.insights(account.id, zone).first()
        // The archived photo is left out; photo 5 is still to be read.
        assertEquals(1, state.unread)
        assertEquals(5, state.total)
        val summary = state.summary
        assertEquals(4, summary.withCameraData)
        assertEquals(listOf(InsightsBar("Canon EOS 6D", 2), InsightsBar("Nikon D700", 2)), summary.cameras)
        assertEquals(listOf(InsightsBar(35.0, 2), InsightsBar(50.0, 2)), summary.focalLengths)
        assertEquals(2, summary.hours[5])
        assertEquals(2, summary.hours[9])
        assertEquals(1, summary.keepers)
    }

    @Test
    fun aBarOpensItsPhotos() = runTest {
        suspend fun ids(filter: InsightsFilter) =
            library.insightsTimeline(account.id, filter, zone).first().map { it.fileId }.sortedDescending()
        assertEquals(listOf(2L, 1L), ids(InsightsFilter.Camera("Nikon D700")))
        assertEquals(listOf(4L, 3L), ids(InsightsFilter.FocalLength(50.0)))
        assertEquals(listOf(2L, 1L), ids(InsightsFilter.Aperture(2.0)))
        assertEquals(listOf(4L, 3L), ids(InsightsFilter.Shutter(1.0 / 250)))
        assertEquals(listOf(4L, 3L), ids(InsightsFilter.Hour(9)))
        assertEquals(listOf(3L), ids(InsightsFilter.Keepers("EF50mm f/1.8 STM", null)))
        assertEquals(emptyList<Long>(), ids(InsightsFilter.Keepers(null, "Nikon D700")))
    }
}
