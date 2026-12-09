/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.cleanup

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.database.library.ARCHIVE_ROOT
import com.nextcloud.photos.core.domain.cleanup.BestShot
import com.nextcloud.photos.core.domain.cleanup.GreyPicture
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The on-device comparison for similar shots (SPEC §7.15): hashes and best shots kept in the index, incrementally. */
@RunWith(AndroidJUnit4::class)
class SimilarIndexerTest {
    private val accounts = FakeAccountRepository()
    private lateinit var databases: LibraryDatabases
    private lateinit var account: Account
    private val previews = FakePreviews()
    private lateinit var indexer: SimilarIndexer
    private lateinit var repository: CleanupRepository

    /** Previews by file id; [cached] says which are on the device without loading. */
    private class FakePreviews : SimilarityPreviews {
        val pictures = mutableMapOf<Long, GreyPicture>()
        val cached = mutableSetOf<Long>()
        val asked = mutableListOf<Pair<Long, Int>>()

        override suspend fun grey(
            account: Account,
            fileId: Long,
            etag: String,
            longEdge: Int,
            fetch: Boolean,
        ): GreyPicture? {
            asked += fileId to longEdge
            return pictures[fileId]?.takeIf { fetch || fileId in cached }?.fitted(longEdge)
        }
    }

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        indexer = SimilarIndexer(databases, previews)
        repository = CleanupRepository(databases)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    /** A smooth gradient (a scene without detail), getting darker to the right or, [reversed], to the left. */
    private fun gradient(reversed: Boolean = false, detail: Boolean = false) = GreyPicture(
        SIDE,
        SIDE,
        FloatArray(SIDE * SIDE) { i ->
            val x = i % SIDE
            val base = if (reversed) 40f + 160f * x / SIDE else 200f - 160f * x / SIDE
            // Fine detail (one pixel) is averaged away by the hashes but counts for sharpness.
            if (detail && (x + i / SIDE) % 2 == 0) base + 20f else base
        },
    )

    @Test
    fun seriesFoundAndTheSharpestShotSuggested() = runTest {
        databases.get(account.id).mediaDao().upsert(
            listOf(
                remotePhoto(1, time = T).toEntityForTest(),
                remotePhoto(2, time = T + 2).toEntityForTest(),
                remotePhoto(3, time = T + 4).toEntityForTest(),
                // Another scene right after.
                remotePhoto(4, time = T + 6).toEntityForTest(),
                // Not on the device yet.
                remotePhoto(5, time = T + 8).toEntityForTest(),
                // Archived: never compared.
                remotePhoto(6, time = T + 3).toEntityForTest().copy(sourceRoot = ARCHIVE_ROOT),
            ),
        )
        previews.pictures += mapOf(
            1L to gradient(),
            2L to gradient(detail = true),
            3L to gradient(),
            4L to gradient(reversed = true),
            5L to gradient(),
        )
        previews.cached += listOf(1L, 2L, 3L, 4L)

        indexer.run(account, fetch = false)

        assertEquals(SimilarCounts(total = 5, compared = 4), repository.similarCounts(account.id).first())
        val set = repository.similarShots(account.id).first().single()
        assertEquals(listOf(1L, 2L, 3L), set.group.ids)
        assertEquals(2L, set.group.best)
        assertEquals(listOf(BestShot.Reason.SHARPEST), set.group.reasons)
        assertEquals(3, set.group.analysed)
        assertEquals(listOf(1L, 3L), set.group.others)
        assertEquals(listOf("IMG_1.jpg", "IMG_2.jpg", "IMG_3.jpg"), set.shots.map { it.single().name })
        // Hashes from the small preview, the best shot from the large one.
        assertTrue(previews.asked.contains(1L to SimilarIndexer.HASH_EDGE))
        assertTrue(previews.asked.contains(1L to BestShot.ANALYSIS_EDGE))
        assertFalse(previews.asked.any { it.first == 4L && it.second == BestShot.ANALYSIS_EDGE })
    }

    @Test
    fun onlyWhatIsMissingIsMeasuredAgain() = runTest {
        val media = databases.get(account.id).mediaDao()
        media.upsert(listOf(remotePhoto(1, time = T).toEntityForTest(), remotePhoto(2, time = T + 1).toEntityForTest()))
        previews.pictures += mapOf(1L to gradient(), 2L to gradient(detail = true))

        // Without loading: nothing cached, nothing compared.
        indexer.run(account, fetch = false)
        assertEquals(0, repository.similarCounts(account.id).first().compared)
        indexer.run(account, fetch = true)
        assertEquals(SimilarCounts(total = 2, compared = 2), repository.similarCounts(account.id).first())

        previews.asked.clear()
        indexer.run(account, fetch = true)
        assertEquals("nothing left to measure", emptyList<Pair<Long, Int>>(), previews.asked)

        // A new version of a photo is compared again.
        media.upsert(listOf(remotePhoto(2, time = T + 1).toEntityForTest().copy(etag = "new")))
        indexer.run(account, fetch = true)
        assertEquals(listOf(2L to SimilarIndexer.HASH_EDGE, 2L to BestShot.ANALYSIS_EDGE), previews.asked)
    }

    @Test
    fun stopsWhenAskedTo() = runTest {
        databases.get(account.id).mediaDao().upsert((1L..3L).map { remotePhoto(it).toEntityForTest() })
        previews.pictures += (1L..3L).associateWith { gradient() }
        indexer.run(account, fetch = true, shouldContinue = { false })
        assertEquals(0, repository.similarCounts(account.id).first().compared)
    }

    @Test
    fun signalsAreStoredInTheIosShape() {
        val signals = BestShot.Signals(sharpness = 7.5f, exposure = 0.9f, highlights = 0.01f)
        val json = SimilarIndexer.encode(signals)
        assertTrue(json, json.contains("\"sharpness\":7.5") && json.contains("\"version\":1"))
        assertEquals(signals, SimilarIndexer.decode(json))
        // iOS JSON with faces and fields Android does not have yet.
        val ios = """{"version":1,"sharpness":8,"exposure":0.8,"highlights":0,"shadows":0,"isUtility":false,""" +
            """"faces":[{"x":0.1,"y":0.2,"width":0.3,"height":0.3,"eyesOpen":0.9}],"aesthetics":0.2,"future":1}"""
        assertEquals(0.9f, SimilarIndexer.decode(ios)?.faces?.single()?.eyesOpen)
        assertNull(SimilarIndexer.decode("not json"))
        assertNull(SimilarIndexer.decode("""{"version":0,"sharpness":1,"exposure":1}"""))
    }

    private companion object {
        const val T = 1_700_000_000L
        const val SIDE = 64
    }
}
