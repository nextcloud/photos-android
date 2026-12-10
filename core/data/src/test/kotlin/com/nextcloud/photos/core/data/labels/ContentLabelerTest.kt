/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.labels

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.database.library.ARCHIVE_ROOT
import com.nextcloud.photos.core.domain.search.ContentLabels.Label
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeSettingsRepository
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/**
 * The on-device labels and text for search (SR-7): cached previews only, each photo version once, resumable, and found
 * by the search chips like the rest of the index; turning it off deletes them.
 */
@RunWith(AndroidJUnit4::class)
class ContentLabelerTest {
    private val accounts = FakeAccountRepository()
    private lateinit var databases: LibraryDatabases
    private lateinit var account: Account
    private val previews = FakePreviews()
    private val recognizer = FakeRecognizer()
    private lateinit var labeler: ContentLabeler
    private lateinit var library: LibraryRepository

    /** Cached previews by file id (a picture per file, so the fake recognizer knows which one it gets). */
    private class FakePreviews : LabelPreviews {
        val cached = mutableMapOf<Long, Bitmap>()
        val asked = mutableListOf<Long>()

        override suspend fun cached(account: Account, fileId: Long, etag: String): Bitmap? {
            asked += fileId
            return cached[fileId]?.let { it.copy(it.config!!, false) }
        }
    }

    /** What is "seen" in a picture, by its width (the file id); [failing] pictures throw. */
    private class FakeRecognizer : ContentRecognizer {
        override var isAvailable = true
        val results = mutableMapOf<Int, Recognition>()
        val failing = mutableSetOf<Int>()
        var seen = 0

        override suspend fun recognize(picture: Bitmap): Recognition {
            seen++
            if (picture.width in failing) throw IOException("no model")
            return results[picture.width] ?: Recognition(emptyList(), emptyList())
        }
    }

    private fun picture(fileId: Long): Bitmap = Bitmap.createBitmap(fileId.toInt(), 1, Bitmap.Config.ARGB_8888)

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        labeler = ContentLabeler(databases, previews, recognizer)
        library = LibraryRepository(databases)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        databases.get(account.id).mediaDao().upsert(
            listOf(
                remotePhoto(1, time = T, path = "/Photos/IMG_1.jpg").toEntityForTest(),
                remotePhoto(2, time = T + 1, path = "/Photos/IMG_2.jpg").toEntityForTest(),
                remotePhoto(3, time = T + 2, path = "/Photos/IMG_3.jpg").toEntityForTest(),
                // Not on the device yet.
                remotePhoto(4, time = T + 3, path = "/Photos/IMG_4.jpg").toEntityForTest(),
                // Archived and videos: never looked at.
                remotePhoto(5, time = T + 4, path = "/.archive/IMG_5.jpg").toEntityForTest()
                    .copy(sourceRoot = ARCHIVE_ROOT),
                remotePhoto(6, time = T + 5, path = "/Photos/VID_6.mp4", mimeType = "video/mp4").toEntityForTest(),
            ),
        )
        (1L..6L).filter { it != 4L }.forEach { previews.cached[it] = picture(it) }
        recognizer.results[1] = Recognition(
            labels = listOf(Label("Dog", 0.92f), Label("Beach", 0.81f), Label("Cat", 0.2f)),
            lines = emptyList(),
        )
        recognizer.results[2] = Recognition(
            labels = listOf(Label("Building", 0.9f)),
            lines = listOf("HOTEL DEL MAR", "  Reception  open 24h "),
        )
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private suspend fun ids(vararg chips: SearchFilter) =
        library.searchTimeline(account.id, chips.toList()).first().map { it.fileId }

    @Test
    fun cachedPreviewsAreRecognisedAndFoundBySearch() = runTest {
        assertEquals(3, labeler.run(account))

        val dao = databases.get(account.id).contentLabelDao()
        assertEquals("dog beach", dao.get(1)?.labels)
        assertEquals("HOTEL DEL MAR\nReception open 24h", dao.get(2)?.text)
        // Looked at, nothing found: kept, so it is not looked at again.
        assertEquals("", dao.get(3)?.labels)
        // Not cached, archived, video: nothing.
        assertNull(dao.get(4))
        assertNull(dao.get(5))
        assertNull(dao.get(6))
        assertEquals(listOf(4L), dao.todo().map { it.fileId })

        // Labels and text are searched like the rest of the index (word prefixes), with the other chips.
        assertEquals(listOf(1L), ids(SearchFilter.Text("dog")))
        assertEquals(listOf(1L), ids(SearchFilter.Text("bea")))
        assertEquals(listOf(2L), ids(SearchFilter.Text("hotel mar")))
        assertEquals(listOf(2L), ids(SearchFilter.Text("reception"), SearchFilter.Photos))
        assertEquals(emptyList<Long>(), ids(SearchFilter.Text("cat")))
        assertEquals(emptyList<Long>(), ids(SearchFilter.Text("dog"), SearchFilter.Videos))
    }

    @Test
    fun eachVersionIsLookedAtOnceAndAgainWhenItChanges() = runTest {
        labeler.run(account)
        val seen = recognizer.seen
        previews.asked.clear()
        assertEquals(0, labeler.run(account))
        assertEquals(seen, recognizer.seen)
        // Only the photo that is not cached is tried again.
        assertEquals(listOf(4L), previews.asked)

        val media = databases.get(account.id).mediaDao()
        media.get(1)!!.let { media.upsert(listOf(it.copy(etag = "new"))) }
        recognizer.results[1] = Recognition(listOf(Label("Snow", 0.95f)), emptyList())
        assertEquals(1, labeler.run(account))
        assertEquals(listOf(1L), ids(SearchFilter.Text("snow")))
        assertEquals(emptyList<Long>(), ids(SearchFilter.Text("dog")))
    }

    @Test
    fun aStoppedRunGoesOnWhereItWas() = runTest {
        // Newest first: 4 (not cached), then 3.
        var allowed = 2
        assertEquals(1, labeler.run(account, shouldContinue = { allowed-- > 0 }))
        assertEquals(listOf(4L, 2L, 1L), databases.get(account.id).contentLabelDao().todo().map { it.fileId })
        assertEquals(2, labeler.run(account))
        assertEquals(listOf(4L), databases.get(account.id).contentLabelDao().todo().map { it.fileId })
    }

    @Test
    fun failuresAreTriedAgainAndRepeatedOnesEndTheRun() = runTest {
        recognizer.failing += listOf(3, 2, 1)
        assertEquals(0, labeler.run(account))
        assertEquals(3, recognizer.seen)
        assertEquals(listOf(4L, 3L, 2L, 1L), databases.get(account.id).contentLabelDao().todo().map { it.fileId })

        recognizer.failing.clear()
        assertEquals(3, labeler.run(account))
    }

    @Test
    fun nothingWithoutARecognizer() = runTest {
        recognizer.isAvailable = false
        assertEquals(0, labeler.run(account))
        assertEquals(0, recognizer.seen)
        assertTrue(previews.asked.isEmpty())
    }

    @Test
    fun turningItOffDeletesWhatWasRecognisedAndStopsTheRuns() = runTest {
        val settings = FakeSettingsRepository(AppSettings(recognizeContent = true))
        val scheduler = FakeScheduler()
        val labeling = ContentLabeling(settings, accounts, databases, recognizer, scheduler)
        labeler.run(account)
        assertEquals(LabelProgress(labeled = 3, total = 4), labeling.progress(account.id).first())
        assertTrue(labeling.enabled.first())

        labeling.setEnabled(false)

        assertFalse(settings.settings.value.recognizeContent)
        assertFalse(labeling.enabled.first())
        assertEquals(listOf(account.id), scheduler.cancelled)
        assertEquals(LabelProgress(labeled = 0, total = 4), labeling.progress(account.id).first())
        assertEquals(emptyList<Long>(), ids(SearchFilter.Text("dog")))
    }

    @Test
    fun runsAreScheduledForEveryAccountWhileItIsOn() = runTest {
        val settings = FakeSettingsRepository()
        val scheduler = FakeScheduler()
        ContentLabeling(settings, accounts, databases, recognizer, scheduler).start(backgroundScope)
        runCurrent()
        assertEquals(listOf(account.id), scheduler.cancelled)
        assertEquals(emptyList<AccountId>(), scheduler.scheduled)

        settings.setRecognizeContent(true)
        runCurrent()
        assertEquals(listOf(account.id), scheduler.scheduled)
    }

    @Test
    fun theSwitchIsOffWithoutARecognizer() = runTest {
        recognizer.isAvailable = false
        val settings = FakeSettingsRepository(AppSettings(recognizeContent = true))
        val labeling = ContentLabeling(settings, accounts, databases, recognizer, FakeScheduler())
        assertFalse(labeling.isAvailable)
        assertFalse(labeling.enabled.first())
    }

    private class FakeScheduler : ContentLabelScheduler {
        val scheduled = mutableListOf<AccountId>()
        val cancelled = mutableListOf<AccountId>()

        override fun schedule(account: AccountId) {
            scheduled += account
        }

        override fun cancel(account: AccountId) {
            cancelled += account
        }
    }

    private companion object {
        const val T = 1_700_000_000L
    }
}
