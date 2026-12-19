/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.cleanup

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.nextcloud.photos.core.backup.DeviceSpace
import com.nextcloud.photos.core.backup.DeviceSpaceSource
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.cleanup.CleanupRepository
import com.nextcloud.photos.core.data.cleanup.DuplicateSet
import com.nextcloud.photos.core.data.cleanup.LosingAlbum
import com.nextcloud.photos.core.data.cleanup.SimilarComparison
import com.nextcloud.photos.core.data.cleanup.SimilarCounts
import com.nextcloud.photos.core.data.cleanup.SimilarProgress
import com.nextcloud.photos.core.data.cleanup.SimilarScheduler
import com.nextcloud.photos.core.data.cleanup.SimilarShotSet
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.data.outbox.PendingDelete
import com.nextcloud.photos.core.domain.cleanup.Cleanup
import com.nextcloud.photos.core.domain.cleanup.Duplicates
import com.nextcloud.photos.core.domain.cleanup.SimilarShots
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AlbumAddResult
import com.nextcloud.photos.core.model.FreeUpEstimate
import com.nextcloud.photos.core.testing.FakeAccountRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Clean up's choices, selection and deletes (SPEC §7.15) over a fake index and outbox. */
@OptIn(ExperimentalCoroutinesApi::class)
class CleanUpViewModelTest {
    private val accounts = FakeAccountRepository()
    private val repository = mockk<CleanupRepository>()
    private val outbox = mockk<Outbox>()
    private val albums = mockk<AlbumRepository>()
    private val a = item(1, "/Photos/a.jpg", size = 300)
    private val copy = item(2, "/Backup/a.jpg", size = 300)
    private val shot = item(3, "/Photos/Screenshot_1.png", size = 50)
    private val video = item(4, "/Photos/film.mp4", size = Cleanup.LARGE_VIDEO_SIZE + 1, mime = "video/mp4")
    private val sets = MutableStateFlow(
        listOf(
            DuplicateSet(
                Duplicates.Group("k", listOf(copy, a)),
                Duplicates.Keeper(2, Duplicates.KeepReason.OLDEST),
            ),
        ),
    )
    private val found = MutableStateFlow(Cleanup.candidates(listOf(shot, video, copy)))
    private val burst1 = item(5, "/Photos/IMG_5.jpg", size = 40)
    private val burst2 = item(6, "/Photos/IMG_6.jpg", size = 50)
    private val burst2Raw = item(7, "/Photos/IMG_6.dng", size = 70)
    private val series = MutableStateFlow(
        listOf(
            SimilarShotSet(
                SimilarShots.Group(
                    ids = listOf(5, 6, 7),
                    shots = listOf(listOf(5), listOf(6, 7)),
                    best = 6,
                    kept = listOf(6, 7),
                    others = listOf(5),
                    bytes = 40,
                ),
                listOf(burst1, burst2, burst2Raw).associateBy { it.fileId },
            ),
        ),
    )
    private val counts = MutableStateFlow(SimilarCounts(total = 10, compared = 4))
    private val scheduler = FakeSimilarScheduler()

    private class FakeSimilarScheduler : SimilarScheduler {
        val scheduled = mutableListOf<AccountId>()
        val now = mutableListOf<AccountId>()
        val progress = MutableStateFlow<SimilarProgress?>(null)

        override fun schedule(account: AccountId) {
            scheduled += account
        }

        override fun compareNow(account: AccountId) {
            now += account
        }

        override fun running(account: AccountId): Flow<SimilarProgress?> = progress

        override fun cancel(account: AccountId) = Unit
    }

    private val findSimilar = MutableStateFlow(true)
    private val comparison = mockk<SimilarComparison>()
    private val space = MutableStateFlow(DeviceSpace(availableBytes = 5_000_000_000L))
    private val deviceSpaces = mockk<DeviceSpaceSource>()

    private fun viewModel() =
        CleanUpViewModel(accounts, repository, outbox, scheduler, albums, comparison, deviceSpaces)

    @Before
    fun setUp() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        every { repository.duplicates(any()) } returns sets
        every { repository.candidates(any()) } returns found
        every { repository.similarShots(any()) } returns series
        every { repository.similarCounts(any()) } returns counts
        every { comparison.enabled } returns findSimilar
        coEvery { comparison.setEnabled(any()) } answers { findSimilar.value = firstArg() }
        every { deviceSpaces.space(any()) } returns space
        coEvery { repository.albumsLosing(any(), any(), any()) } returns listOf(LosingAlbum(TRIP, "Trip"))
        coEvery { albums.add(any(), any(), any()) } returns AlbumAddResult(added = 1, notOwn = 0)
        coEvery { outbox.delete(any(), any()) } returns PendingDelete(account.id, listOf(PENDING))
        coEvery { outbox.undo(any<PendingDelete>()) } returns 1
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private suspend fun ReceiveTurbine<CleanUpUiState>.awaitUntil(
        predicate: (CleanUpUiState) -> Boolean,
    ): CleanUpUiState {
        while (true) {
            val state = awaitItem()
            if (predicate(state)) return state
        }
    }

    @Test
    fun totalsCountEachFileOnce() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            val state = awaitUntil { it.loaded }
            // The copy (300) is a duplicate and in no category here; the screenshot and the video once each.
            assertEquals(listOf(1L), state.items(CleanUpSection.DUPLICATES).map { it.fileId })
            assertEquals(300 + 50 + Cleanup.LARGE_VIDEO_SIZE + 1 + 40, state.totalBytes)
            assertEquals(listOf(5L), state.items(CleanUpSection.SIMILAR_SHOTS).map { it.fileId })
            assertEquals(listOf(4L), state.items(CleanUpSection.LARGE_VIDEOS).map { it.fileId })
            assertEquals(listOf(3L), state.items(CleanUpSection.SCREENSHOTS).map { it.fileId })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun keepingAnotherCopyDeletesTheSuggestedOneAfterConfirmation() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            awaitUntil { it.loaded }
            viewModel.keep("k", 1)
            val chosen = awaitUntil { it.duplicates?.single()?.keptId == 1L }
            assertTrue(chosen.duplicates!!.single().userChose)
            viewModel.askDeleteCopies("k")
            val asking = awaitUntil { it.confirm != null }
            assertEquals(listOf(2L), asking.confirm!!.items.map { it.fileId })
            assertEquals(listOf("Trip"), asking.confirm!!.albums)
            assertEquals(KeepInAlbums(1, listOf(TRIP)), asking.confirm!!.keep)
            viewModel.confirmDelete()
            val deleted = awaitUntil { it.deleted != null }
            assertNull(deleted.confirm)
            coVerify { outbox.delete(any(), listOf(2L)) }
            viewModel.undoDelete()
            assertNull(awaitUntil { it.deleted == null }.deleted)
            coVerify { outbox.undo(deleted.deleted!!.pending) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun keepInAlbumsAddsTheKeptCopyBeforeTheDelete() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            awaitUntil { it.loaded }
            viewModel.askDeleteCopies("k")
            awaitUntil { it.confirm != null }
            viewModel.confirmDelete(keepInAlbums = true)
            awaitUntil { it.deleted != null }
            coVerifyOrder {
                albums.add(any(), TRIP, listOf(2L))
                outbox.delete(any(), listOf(1L))
            }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aSharedKeptCopyCannotKeepTheAlbums() = runTest {
        sets.value = listOf(
            DuplicateSet(
                Duplicates.Group("k", listOf(copy.copy(path = "dav:/photos/bob/albums/x/a.jpg"), a)),
                Duplicates.Keeper(2, Duplicates.KeepReason.OLDEST),
            ),
        )
        val viewModel = viewModel()
        viewModel.state.test {
            awaitUntil { it.loaded }
            viewModel.askDeleteCopies("k")
            val confirm = awaitUntil { it.confirm != null }.confirm!!
            assertNull(confirm.keep)
            assertTrue(confirm.keptShared)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun selectAllAndDeleteASection() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            awaitUntil { it.loaded }
            viewModel.toggleAll(CleanUpSection.SCREENSHOTS)
            assertEquals(setOf(3L), awaitUntil { it.selection.isNotEmpty() }.selection)
            viewModel.toggleAll(CleanUpSection.SCREENSHOTS)
            assertTrue(awaitUntil { it.selection.isEmpty() }.selection.isEmpty())
            viewModel.toggle(4)
            awaitUntil { it.selection == setOf(4L) }
            viewModel.askDeleteSelection(CleanUpSection.LARGE_VIDEOS)
            assertEquals(Cleanup.LARGE_VIDEO_SIZE + 1, awaitUntil { it.confirm != null }.confirm!!.bytes)
            viewModel.dismissConfirm()
            val dismissed = awaitUntil { it.confirm == null }
            assertFalse(dismissed.selection.isEmpty())
            viewModel.askDeleteSelection(CleanUpSection.LARGE_VIDEOS)
            awaitUntil { it.confirm != null }
            viewModel.confirmDelete()
            awaitUntil { it.deleted != null && it.selection.isEmpty() }
            coVerify { outbox.delete(any(), listOf(4L)) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    /** The best shot is kept; keeping another shot deletes the best one with all its files, after confirmation. */
    @Test
    fun keepingAnotherShotDeletesTheBestShotWithItsCopies() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            val state = awaitUntil { it.loaded }
            val review = state.similar!!.single()
            assertEquals(6L, review.keptShot)
            assertFalse(review.userChose)
            assertEquals(listOf(burst2), state.previews(CleanUpSection.SIMILAR_SHOTS))
            assertFalse(state.similarStatus.complete)
            assertEquals(1, scheduler.scheduled.size)

            viewModel.keepShot(5, 5)
            val chosen = awaitUntil { it.similar?.single()?.userChose == true }
            assertEquals(listOf(6L, 7L), chosen.items(CleanUpSection.SIMILAR_SHOTS).map { it.fileId })
            viewModel.askDeleteShots(5)
            val asking = awaitUntil { it.confirm != null }
            assertEquals(120L, asking.confirm!!.bytes)
            viewModel.confirmDelete()
            awaitUntil { it.deleted != null }
            coVerify { outbox.delete(any(), listOf(6L, 7L)) }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun compareNowAndItsProgress() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            awaitUntil { it.loaded }
            viewModel.compareNow()
            assertEquals(1, scheduler.now.size)
            scheduler.progress.value = SimilarProgress(3, 6)
            assertEquals(SimilarProgress(3, 6), awaitUntil { it.similarStatus.running != null }.similarStatus.running)
            counts.value = SimilarCounts(total = 10, compared = 10)
            assertTrue(awaitUntil { it.similarStatus.complete }.similarStatus.complete)
            cancelAndIgnoreRemainingEvents()
        }
    }

    /**
     * "Find similar photos" off (as iOS): nothing is compared or asked for, the row and the screen say so, and "Turn
     * on" turns the setting on, after which the comparison is asked for.
     */
    @Test
    fun similarShotsWhileFindingThemIsOff() = runTest {
        findSimilar.value = false
        val viewModel = viewModel()
        viewModel.state.test {
            val off = awaitUntil { it.loaded }
            assertTrue(off.similarStatus.off)
            assertEquals(emptyList<SimilarReview>(), off.similar)
            assertTrue(scheduler.scheduled.isEmpty())
            viewModel.turnOnSimilar()
            val on = awaitUntil { !it.similarStatus.off && it.similar.orEmpty().isNotEmpty() }
            assertEquals(1, on.similar.orEmpty().size)
            assertEquals(1, scheduler.scheduled.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    /** "On this phone" (as iOS §19.3): the storage left, and the free-up estimate where free-up can run. */
    @Test
    fun deviceSpace() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            val unavailable = awaitUntil { it.deviceSpace != null }.deviceSpace!!
            assertEquals(5_000_000_000L, unavailable.availableBytes)
            assertFalse(unavailable.canFreeUp)
            space.value = DeviceSpace(5_000_000_000L, FreeUpEstimate(count = 12, bytes = 3_100_000_000L))
            assertTrue(awaitUntil { it.deviceSpace?.canFreeUp == true }.deviceSpace!!.canFreeUp)
            cancelAndIgnoreRemainingEvents()
        }
    }

    /** A file that is gone from the index (deleted elsewhere) leaves the selection. */
    @Test
    fun selectionFollowsTheIndex() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            awaitUntil { it.loaded }
            viewModel.toggle(3)
            awaitUntil { it.selection == setOf(3L) }
            found.value = Cleanup.candidates(listOf(video))
            assertTrue(awaitUntil { it.items(CleanUpSection.SCREENSHOTS).isEmpty() }.selection.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    private companion object {
        const val PENDING = 7L
        const val TRIP = 11L
    }
}
