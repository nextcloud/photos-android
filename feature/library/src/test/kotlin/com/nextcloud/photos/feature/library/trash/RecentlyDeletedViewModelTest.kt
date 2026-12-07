/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.trash

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.model.TrashedItem
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.remotePhoto
import com.nextcloud.photos.feature.library.LibraryTestEnvironment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.seconds

/** Recently deleted (SPEC §7.14) over a fake trash bin and the real index: list, restore, delete, empty. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class RecentlyDeletedViewModelTest {
    private val env = LibraryTestEnvironment()
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        account = env.signIn()
        env.trash.items = listOf(
            trashed("IMG_1.jpg", 1, deletedAt = 300),
            trashed("clip.mp4", 2, deletedAt = 200, mime = "video/mp4"),
            trashed("notes.txt", 3, deletedAt = 400, mime = "text/plain"),
            trashed("IMG_4.jpg", 4, deletedAt = 100),
        )
    }

    @After
    fun tearDown() = runTest {
        env.cleanUp(account)
        Dispatchers.resetMain()
    }

    private fun viewModel() = RecentlyDeletedViewModel(env.accounts, env.trashRepository, env.network)

    private suspend fun ReceiveTurbine<RecentlyDeletedUiState>.awaitUntil(
        predicate: (RecentlyDeletedUiState) -> Boolean,
    ): RecentlyDeletedUiState {
        while (true) {
            val state = awaitItem()
            if (predicate(state)) return state
        }
    }

    @Test
    fun listsThePhotosAndVideosNewestDeletionFirst() = runTest {
        val viewModel = viewModel()
        viewModel.state.test(timeout = 10.seconds) {
            viewModel.refresh()
            val state = awaitUntil { it.loaded }
            assertEquals(listOf(1L, 2L, 4L), state.items.map { it.fileId })
            assertNull(state.failure)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun restoreTakesTheSelectionOutAndBringsThePhotoBack() = runTest {
        env.server.put(remotePhoto(1))
        val viewModel = viewModel()
        viewModel.state.test(timeout = 10.seconds) {
            viewModel.refresh()
            val loaded = awaitUntil { it.loaded }
            viewModel.toggle(loaded.items[0])
            viewModel.restore(awaitUntil { it.selection.isNotEmpty() }.selectedItems)
            val after = awaitUntil { it.message != null && !it.busy }
            assertEquals(TrashMessage.Restored(1), after.message)
            assertTrue(after.selection.isEmpty())
            assertEquals(listOf(2L, 4L), after.items.map { it.fileId })
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(listOf("IMG_1.jpg.d300"), env.trash.restored)
        // The library synced afterwards: the restored photo is in it.
        assertEquals(
            listOf(1L),
            env.repository.timeline(account.id, TimelineFilter.ALL).first().map { it.fileId },
        )
    }

    @Test
    fun deletingForGoodAsksFirst() = runTest {
        val viewModel = viewModel()
        viewModel.state.test(timeout = 10.seconds) {
            viewModel.refresh()
            val loaded = awaitUntil { it.loaded }
            viewModel.requestDelete(loaded.items.take(2))
            assertEquals(
                TrashConfirmation.Delete(loaded.items.take(2)),
                awaitUntil {
                    it.confirmation != null
                }.confirmation,
            )
            assertTrue(env.trash.deleted.isEmpty())
            viewModel.confirm()
            assertEquals(TrashMessage.Deleted(2), awaitUntil { it.message != null }.message)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(setOf("IMG_1.jpg.d300", "clip.mp4.d200"), env.trash.deleted.toSet())
    }

    @Test
    fun emptyEmptiesTheWholeTrashBinAfterTheConfirmation() = runTest {
        val viewModel = viewModel()
        viewModel.state.test(timeout = 10.seconds) {
            viewModel.refresh()
            awaitUntil { it.loaded }
            viewModel.requestEmpty()
            awaitUntil { it.confirmation == TrashConfirmation.Empty }
            viewModel.dismissConfirmation()
            awaitUntil { it.confirmation == null }
            assertEquals(0, env.trash.emptied)
            viewModel.requestEmpty()
            awaitUntil { it.confirmation == TrashConfirmation.Empty }
            viewModel.confirm()
            assertEquals(TrashMessage.Emptied, awaitUntil { it.message != null }.message)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(1, env.trash.emptied)
    }

    @Test
    fun aFailedRestoreIsReported() = runTest {
        env.trash.failingRestores["IMG_1.jpg.d300"] = NetworkException(NetworkFailure.OTHER, httpStatus = 500)
        val viewModel = viewModel()
        viewModel.state.test(timeout = 10.seconds) {
            viewModel.refresh()
            val loaded = awaitUntil { it.loaded }
            viewModel.restore(loaded.items.take(1))
            assertEquals(TrashMessage.Failed(1), awaitUntil { it.message != null }.message)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aFailedReadingIsShown() = runTest {
        env.trash.failure = NetworkException(NetworkFailure.UNREACHABLE)
        val viewModel = viewModel()
        viewModel.state.test(timeout = 10.seconds) {
            viewModel.refresh()
            assertEquals(NetworkFailure.UNREACHABLE, awaitUntil { it.loaded }.failure)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun trashed(name: String, fileId: Long, deletedAt: Long, mime: String = "image/jpeg") =
        TrashedItem("$name.d$deletedAt", fileId, name, "Photos/$name", deletedAt, mime, 1)
}
