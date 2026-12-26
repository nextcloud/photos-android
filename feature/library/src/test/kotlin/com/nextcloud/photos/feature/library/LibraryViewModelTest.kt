/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.nextcloud.photos.core.data.library.LaunchSyncGate
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.data.library.SyncReason
import com.nextcloud.photos.core.domain.editing.Adjustment
import com.nextcloud.photos.core.domain.editing.BuiltInPreset
import com.nextcloud.photos.core.domain.editing.EditRecipe
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.editing.SaveProblem
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.CullingCommand
import com.nextcloud.photos.core.model.CullingFilter
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.DeviceBackup
import com.nextcloud.photos.core.model.DeviceMediaIds
import com.nextcloud.photos.core.model.FolderView
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.ReceivedShare
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.tags.RemoteTag
import com.nextcloud.photos.core.testing.remotePhoto
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant

/** The Library's loading, empty, offline and error states (SPEC §6.3) over the real index and sync engine. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class LibraryViewModelTest {
    private val env = LibraryTestEnvironment()
    private val store = ViewModelStore()
    private lateinit var account: Account
    private val otherAccounts = mutableListOf<Account>()

    @Before
    fun setUp() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        account = env.signIn()
    }

    @After
    fun tearDown() = runTest {
        // The ViewModels first: they watch the databases until they are cleared.
        store.clear()
        env.cleanUp(account)
        otherAccounts.forEach { env.cleanUp(it) }
        Dispatchers.resetMain()
    }

    private fun viewModel(): LibraryViewModel = ViewModelProvider(
        store,
        viewModelFactory {
            initializer {
                LibraryViewModel(
                    env.accounts,
                    env.repository,
                    env.albums,
                    env.folders,
                    env.sync,
                    env.outbox,
                    env.probes,
                    env.settings,
                    SavedStateHandle(),
                    env.network,
                    env.orders,
                    env.deviceSource,
                    env.backup,
                    env.archives,
                    env.memories,
                    env.tags,
                    env.people,
                    env.smartAlbums,
                    env.looks,
                    env.culling,
                    env.lookBatch,
                    env.partners,
                    env.launchGate,
                )
            }
        },
    )[LibraryViewModel::class.java]

    private companion object {
        const val T = 1_780_000_000L
        const val UNDO_WAIT_MILLIS = 5_000L
        const val POLL_MILLIS = 10L

        /** Long enough for a sync of a few photos to have started on Room's threads. */
        const val SETTLE_MILLIS = 300L
    }

    private suspend fun ReceiveTurbine<LibraryUiState>.awaitUntil(
        predicate: (LibraryUiState) -> Boolean,
    ): LibraryUiState {
        while (true) {
            val state = awaitItem()
            if (predicate(state)) return state
        }
    }

    /** "Ratings and flags" (SPEC §7.8, as iOS): Picks, Hide rejected and "Delete rejected…" with its confirmation. */
    @Test
    fun ratingsFilterAndDeleteRejected() = runTest {
        env.server.put(remotePhoto(1), remotePhoto(2), remotePhoto(3), remotePhoto(4))
        val viewModel = viewModel()
        viewModel.state.test {
            awaitUntil { it.photoCount == 4 && !it.sync.running }
            env.culling.apply(account, CullingCommand.Flag(CullingFlag.PICK), listOf(1))
            env.culling.apply(account, CullingCommand.Flag(CullingFlag.REJECT), listOf(2, 3))
            env.culling.apply(account, CullingCommand.Rate(4), listOf(4))

            viewModel.setCullingFilter(CullingFilter.Picks)
            assertEquals(listOf(1L), awaitUntil { it.photoCount == 1 }.photoIds())
            viewModel.setCullingFilter(CullingFilter.NotRejected)
            assertEquals(setOf(1L, 4L), awaitUntil { it.photoCount == 2 }.photoIds().toSet())
            viewModel.setCullingFilter(CullingFilter.Rating(4))
            assertEquals(listOf(4L), awaitUntil { it.photoCount == 1 && it.culling is CullingFilter.Rating }.photoIds())

            viewModel.requestDeleteRejected()
            val prompt = awaitUntil { it.rejected != null }.rejected as RejectedPrompt.Confirm
            assertEquals(setOf(2L, 3L), prompt.fileIds.toSet())
            viewModel.confirmDeleteRejected()
            assertEquals(2, awaitUntil { it.deleted != null }.deleted?.count)

            viewModel.setCullingFilter(CullingFilter.All)
            assertEquals(
                setOf(1L, 4L),
                awaitUntil {
                    it.photoCount == 2 && it.culling == CullingFilter.All
                }.photoIds().toSet(),
            )
            viewModel.requestDeleteRejected()
            assertEquals(
                RejectedPrompt.NoneRejected,
                awaitUntil {
                    it.rejected == RejectedPrompt.NoneRejected
                }.rejected,
            )
            cancelAndIgnoreRemainingEvents()
        }
    }

    /** Partner sharing (SH-8): a received folder's photos join the Library with the partner's name, or are hidden. */
    @Test
    fun partnerPhotosAreMarkedAndCanBeHidden() = runTest {
        env.server.put(remotePhoto(1), remotePhoto(2, path = "/Anna's photos/IMG_2.jpg"))
        val anna = ReceivedShare("/Anna's photos", isFolder = true, shareType = 0, "anna", "Anna")
        val viewModel = viewModel()
        viewModel.state.test {
            // Only the timeline folder at first.
            assertEquals(listOf(1L), awaitUntil { it.photoCount == 1 && !it.sync.running }.photoIds())

            env.partners.setIncluded(account, anna, included = true)
            val marked = awaitUntil { it.photoCount == 2 && it.partnerPhotos == true }
            val partner = marked.items.filterIsInstance<GridItem.Photo>().single { it.entry.fileId == 2L }.entry
            assertEquals("Anna", partner.partner)

            viewModel.setPartnerPhotosShown(false)
            assertEquals(listOf(1L), awaitUntil { it.photoCount == 1 && it.partnerPhotos == false }.photoIds())

            // Removed: its photos leave the index, the filter menu has no "Hide partner photos".
            viewModel.setPartnerPhotosShown(true)
            env.partners.setIncluded(account, anna, included = false)
            assertEquals(listOf(1L), awaitUntil { it.photoCount == 1 && it.partnerPhotos == null }.photoIds())
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun LibraryUiState.photoIds() = items.filterIsInstance<GridItem.Photo>().map { it.entry.fileId }

    @Test
    fun tilesOnScreenGetTheirVideoDuration() = runTest {
        env.server.put(
            remotePhoto(1, path = "/Photos/VID_1.mp4", mimeType = "video/mp4"),
            remotePhoto(2, path = "/Photos/PXL_20250101_120000000.MP.jpg"),
            remotePhoto(3),
        )
        val viewModel = viewModel()
        viewModel.state.test {
            val photos = awaitUntil { it.content == LibraryContent.Photos && !it.sync.running }
                .items.filterIsInstance<GridItem.Photo>()
            photos.forEach { viewModel.tileProbes.shown(it.entry) }
            val video = awaitUntil { state ->
                state.items.filterIsInstance<GridItem.Photo>().any { it.entry.durationMs != null }
            }.items.filterIsInstance<GridItem.Photo>().single { it.entry.fileId == 1L }
            assertEquals(42_000L, video.entry.durationMs)
            // Videos and photos named like motion photos are read, once; other photos are not.
            photos.forEach { viewModel.tileProbes.shown(it.entry) }
            assertEquals(listOf(1L, 2L), env.probed.sorted())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun thePickerInsideAnAlbumOffersOwnPhotosThatAreNotInIt() = runTest {
        env.server.put(remotePhoto(1), remotePhoto(2), remotePhoto(3), remotePhoto(4).copy(mountType = "shared"))
        val albumId = env.albums.create(account.id, "Trip")
        val viewModel = viewModel()
        viewModel.setPicker(albumId)
        viewModel.state.test {
            val first = awaitUntil { it.photoCount == 3 && !it.sync.running && it.album != null }
            assertTrue(first.picking)
            assertEquals("Trip", first.album?.name)
            // The shared photo is left out and counted (AL-4: only own files can be in albums).
            assertEquals(1, first.sharedLeftOut)

            env.albums.add(account.id, albumId, listOf(2))
            val after = awaitUntil { it.photoCount == 2 }
            assertEquals(listOf(3L, 1L), after.items.filterIsInstance<GridItem.Photo>().map { it.entry.fileId })

            viewModel.setSelection(setOf(3L, 1L))
            assertEquals(setOf(3L, 1L), viewModel.selectedFileIds().toSet())
            cancelAndIgnoreRemainingEvents()
        }
    }

    /**
     * App start with photos in the index (SPEC §4.2): the launch sync, which writes the whole index again when the
     * folder changed on the server, waits until the Library shows the index. Before, its writes held up the first
     * read of the index and the Library stayed blank for seconds with large libraries.
     */
    @Test
    fun launchSyncWaitsUntilTheIndexShows() = runTest {
        env.server.put(remotePhoto(1), remotePhoto(2))
        LibrarySync(env.databases, env.features, env.credentials, env.server, env.health, Clock.systemUTC())
            .sync(account, SyncReason.LAUNCH)
        // Since the last start the folder changed on the server.
        env.server.put(remotePhoto(3))
        env.server.requests.clear()

        val viewModel = viewModel()
        // Nothing shows the Library yet: no sync. Real time, as the sync would write on Room's threads.
        Thread.sleep(SETTLE_MILLIS)
        assertTrue(env.server.requests.isEmpty())
        assertFalse(env.sync.status(account.id).first().running)
        assertFalse(env.launchGate.isOpen)

        viewModel.state.test {
            // The index first, as it was; then what the sync found.
            val first = awaitUntil { it.loaded }
            assertEquals(listOf(2L, 1L), first.photoIds())
            assertTrue(env.launchGate.isOpen)
            assertEquals(listOf(3L, 2L, 1L), awaitUntil { it.photoCount == 3 && !it.sync.running }.photoIds())
            cancelAndIgnoreRemainingEvents()
        }
    }

    /** Where nothing shows the Library (a periodic sync in the background), the sync starts after a short wait. */
    @Test
    fun launchSyncStartsAfterAWaitWithoutTheLibrary() = runTest {
        env.server.put(remotePhoto(1))
        viewModel()
        advanceTimeBy(LaunchSyncGate.MAX_WAIT_MILLIS / 2)
        assertTrue(env.server.requests.isEmpty())

        advanceTimeBy(LaunchSyncGate.MAX_WAIT_MILLIS)
        val end = System.currentTimeMillis() + UNDO_WAIT_MILLIS
        while (env.server.requests.isEmpty() && System.currentTimeMillis() < end) Thread.sleep(POLL_MILLIS)
        assertTrue(env.launchGate.isOpen)
        assertTrue(env.server.requests.isNotEmpty())
    }

    @Test
    fun switchingTheAccountShowsOnlyTheOtherAccountsPhotos() = runTest {
        env.server.put(remotePhoto(1), remotePhoto(2))
        val viewModel = viewModel()
        viewModel.state.test {
            awaitUntil { it.photoCount == 2 && !it.sync.running }

            // The second account (another server, where file ids repeat) has one photo, which its first sync reads.
            env.server.remove(1, 2)
            env.server.put(remotePhoto(7))
            val other = env.signIn(userId = "bob", server = "https://other.example.com").also { otherAccounts += it }
            env.accounts.setCurrent(other.id)

            // No state of the new account ever carries the previous account's timeline.
            val switched = awaitUntil { it.account?.id == other.id }
            assertTrue(switched.items.filterIsInstance<GridItem.Photo>().none { it.entry.fileId in setOf(1L, 2L) })
            val synced = awaitUntil { it.account?.id == other.id && it.photoCount == 1 && !it.sync.running }
            assertEquals(listOf(7L), synced.items.filterIsInstance<GridItem.Photo>().map { it.entry.fileId })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun columnChangesWithinTheSameGroupingKeepTheTimeline() = runTest {
        env.server.put(remotePhoto(1), remotePhoto(2), remotePhoto(3))
        val viewModel = viewModel()
        viewModel.state.test {
            val before = awaitUntil { it.content == LibraryContent.Photos && !it.sync.running }.items
            // 3 to 5 columns show days: the same list, not rebuilt.
            viewModel.setColumns(3)
            assertSame(before, awaitUntil { it.columns == 3 }.items)
            // 6 columns and more show months.
            viewModel.setColumns(6)
            val months = awaitUntil { it.columns == 6 && it.items !== before }.items
            assertEquals(1, months.count { it is GridItem.Header })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun devicePhotosThatAreNotBackedUpStandAmongTheServersPhotos() = runTest {
        env.server.put(remotePhoto(1, time = T + 100), remotePhoto(2, time = T + 300))
        env.device.value = listOf(device(10, T + 200), device(11, T + 400, BackupState.FAILED))
        val viewModel = viewModel()
        viewModel.state.test {
            val state = awaitUntil { it.photoCount == 4 && !it.sync.running }
            val photos = state.items.filterIsInstance<GridItem.Photo>().map { it.entry }
            assertEquals(
                listOf(DeviceMediaIds.of(11), 2L, DeviceMediaIds.of(10), 1L),
                photos.map { it.fileId },
            )
            assertEquals(DeviceBackup.FAILED, photos.first().device)

            // The server's actions leave device photos out; "Back up now" takes them.
            viewModel.setSelection(setOf(DeviceMediaIds.of(10), 2L))
            assertEquals(listOf(2L), viewModel.selectedFileIds())
            viewModel.backUpSelection()
            assertEquals(listOf(listOf(10L)), env.backedUp)

            // Once backed up the device photo leaves the timeline (its server copy shows after the next sync).
            env.device.value = listOf(device(11, T + 400, BackupState.FAILED))
            awaitUntil { it.photoCount == 3 }

            // Favourites have no device photos (and none of the server's photos is one).
            viewModel.setFilter(TimelineFilter.FAVORITES)
            awaitUntil { it.filter == TimelineFilter.FAVORITES && it.photoCount == 0 }
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun device(id: Long, time: Long, state: BackupState = BackupState.QUEUED) = BackupLedgerItem(
        mediaStoreId = id,
        volume = "external_primary",
        relativePath = "DCIM/Camera/",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        video = false,
        size = 1,
        dateTaken = time * 1000,
        dateModified = time,
        dateAdded = time,
        generationAdded = null,
        generationModified = null,
        folder = "DCIM/Camera/",
        state = state,
        remotePath = null,
        firstSeen = 0,
        updatedAt = 0,
    )

    @Test
    fun emptyServerEndsInTheEmptyStateAfterTheFirstSync() = runTest {
        viewModel().state.test {
            val state = awaitUntil { it.content == LibraryContent.Empty }
            assertNull(state.banner)
            cancelAndIgnoreRemainingEvents()
        }
    }

    /** A folder (FS-1, FS-2) shows its own photos, read from the server, and the folder; a failure shows too. */
    @Test
    fun aFolderShowsItsPhotosAndRecoversFromAFailure() = runTest {
        env.server.put(remotePhoto(1))
        env.folderService.failure = NetworkFailure.UNREACHABLE
        val viewModel = viewModel()
        viewModel.setFolder(FolderView.SHARED, "/Lisbon/")
        viewModel.state.test {
            val failed = awaitUntil { it.content == LibraryContent.Failed(NetworkFailure.UNREACHABLE) }
            assertEquals(FolderSource(FolderView.SHARED, "/Lisbon"), failed.folderSource)

            env.folderService.failure = null
            env.folderService.put(
                "/Lisbon",
                shared = true,
                photos = listOf(remotePhoto(7, path = "/Lisbon/a.jpg"), remotePhoto(8, path = "/Lisbon/b.jpg")),
            )
            viewModel.refresh()

            val state = awaitUntil { it.content == LibraryContent.Photos && !it.sync.running && it.folder != null }
            assertEquals(2, state.photoCount)
            assertEquals("Lisbon", state.folder?.name)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun failedFirstSyncShowsTheErrorAndTryAgainRecovers() = runTest {
        env.server.failure = NetworkException(NetworkFailure.MAINTENANCE)
        val viewModel = viewModel()
        viewModel.state.test {
            awaitUntil { it.content == LibraryContent.Failed(NetworkFailure.MAINTENANCE) }

            env.server.failure = null
            env.server.put(remotePhoto(1), remotePhoto(2))
            viewModel.refresh()

            val state = awaitUntil { it.content == LibraryContent.Photos && !it.sync.running }
            assertEquals(2, state.photoCount)
            assertNull(state.banner)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun offlineWithoutPhotosShowsTheOfflineStateAndSyncsWhenBackOnline() = runTest {
        env.network.online.value = false
        env.server.failure = NetworkException(NetworkFailure.UNREACHABLE)
        viewModel().state.test {
            awaitUntil { it.content == LibraryContent.Offline && it.sync.failure == NetworkFailure.UNREACHABLE }

            env.server.failure = null
            env.server.put(remotePhoto(1))
            env.network.online.value = true

            val state = awaitUntil { it.content == LibraryContent.Photos && !it.sync.running }
            assertNull(state.sync.failure)
            assertNull(state.banner)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun cachedPhotosStayWithABannerWhenOfflineOrWhenTheServerFails() = runTest {
        env.server.put(remotePhoto(1))
        val viewModel = viewModel()
        viewModel.state.test {
            awaitUntil { it.content == LibraryContent.Photos && it.sync.lastSuccess != null }

            env.server.failure = NetworkException(NetworkFailure.UNTRUSTED_CERTIFICATE)
            viewModel.refresh()
            val failed = awaitUntil { it.banner != null }
            assertEquals(LibraryBanner.Failed(NetworkFailure.UNTRUSTED_CERTIFICATE), failed.banner)
            assertEquals(LibraryContent.Photos, failed.content)

            env.network.online.value = false
            val offline = awaitUntil { !it.online }
            assertEquals(LibraryBanner.Offline, offline.banner)
            assertEquals(LibraryContent.Photos, offline.content)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun theSelectionAndTheDeleteNoticeReachTheScreen() = runTest {
        env.server.put(remotePhoto(1), remotePhoto(2))
        val viewModel = viewModel()
        viewModel.state.test {
            awaitUntil { it.photoCount == 2 && !it.sync.running }
            viewModel.setSelection(setOf(1L))
            assertEquals(setOf(1L), awaitUntil { it.selection.isNotEmpty() }.selection)
            // A selection just set counts at once, as the keyboard and the context menu need (SPEC §6.6).
            assertEquals(listOf(1L), viewModel.selectedFileIds())
            viewModel.deleteSelection()
            val deleted = awaitUntil { it.deleted != null }
            assertEquals(1, deleted.deleted?.count)
            assertEquals(emptySet<Long>(), deleted.selection)
            viewModel.undoDelete()
            awaitUntil { it.deleted == null }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun archivingTheSelectionMovesItToTheArchiveWithUndo() = runTest {
        env.server.put(remotePhoto(1), remotePhoto(2), remotePhoto(3))
        val library = viewModel()
        library.state.test {
            awaitUntil { it.photoCount == 3 && !it.sync.running }
            library.setSelection(setOf(2L))
            library.archiveSelection()
            val archived = awaitUntil { it.archived != null && it.photoCount == 2 }
            assertEquals(1, archived.archived?.count)
            assertEquals(false, archived.archived?.unarchived)
            assertEquals("/.archive/Photos/IMG_2.jpg", env.repository.item(account.id, 2).first()?.path)

            library.undoArchive()
            val back = awaitUntil { it.archived == null && it.photoCount == 3 }
            assertEquals(listOf(3L, 2L, 1L), back.items.filterIsInstance<GridItem.Photo>().map { it.entry.fileId })
            cancelAndIgnoreRemainingEvents()
        }
    }

    /** Apply Preset ▸ on a selection: the preset as a recipe, each photo's turns kept, with Undo (SPEC §7.16). */
    @Test
    fun applyPresetOnSelection() = runTest {
        env.server.put(remotePhoto(1), remotePhoto(2))
        env.edits.save(account, 2, EditRecipe(PhotoEdits(rotation = 1), updatedAt = Instant.ofEpochSecond(T)))
        val library = viewModel()
        library.state.test {
            val loaded = awaitUntil { it.photoCount == 2 && !it.sync.running && it.presets.isNotEmpty() }
            val warm = loaded.presets.first { it.builtIn == BuiltInPreset.WARM }
            library.setSelection(setOf(1L, 2L))
            library.applyPresetOnSelection(warm)
            val pasted = awaitUntil { it.pasted != null }
            assertEquals(2, pasted.pasted?.count)
            assertNull(pasted.lookResult)
            assertEquals(0.3, env.edits.recipe(account.id, 1)!!.edits[Adjustment.WARMTH], 0.0)
            assertEquals(1, env.edits.recipe(account.id, 2)!!.edits.rotation)
            cancelAndIgnoreRemainingEvents()
        }
        coVerify(exactly = 0) { env.fileSaver.overwrite(any(), any(), any(), any()) }
    }

    /**
     * With "Apply Edits to the File" on, a preset is written into the files that can take it (one sync at the end),
     * the others get the recipe (as iOS `applyLook`).
     */
    @Test
    fun applyPresetWritesFilesWhenApplyToFileIsOn() = runTest {
        env.server.put(remotePhoto(1), remotePhoto(2), remotePhoto(3))
        env.editorSettings.applyToFile = true
        every { env.fileSaver.overwriteProblem(any()) } answers {
            if (firstArg<MediaItem>().fileId == 3L) SaveProblem.READ_ONLY else null
        }
        coEvery { env.fileSaver.overwrite(any(), match { it.fileId == 1L }, any(), false) } returns null
        coEvery { env.fileSaver.overwrite(any(), match { it.fileId == 2L }, any(), false) } returns
            SaveProblem.CHANGED_ON_SERVER
        val library = viewModel()
        library.state.test {
            val loaded = awaitUntil { it.photoCount == 3 && !it.sync.running && it.presets.isNotEmpty() }
            library.setSelection(setOf(1L, 2L, 3L))
            library.applyPresetOnSelection(loaded.presets.first { it.builtIn == BuiltInPreset.VIVID })
            val done = awaitUntil { it.lookResult != null && it.lookProgress == null }
            val result = done.lookResult!!
            assertEquals(1, result.written)
            assertEquals(1, result.failed)
            assertEquals(setOf(3L), result.pasted.before.keys)
            assertEquals(2, result.edited)
            assertNull(env.edits.recipe(account.id, 1))
            assertEquals(1.06, env.edits.recipe(account.id, 3)!!.edits[Adjustment.CONTRAST], 0.0)
            library.dismissLookResult()
            awaitUntil { it.lookResult == null }
            cancelAndIgnoreRemainingEvents()
        }
        coVerify(exactly = 1) { env.fileSaver.syncChanged(any()) }
    }

    /** Copy Edits on an edited photo, Paste Edits on others (their own turns stay), with Undo (SPEC §7.16). */
    @Test
    fun copyAndPasteEditsWithUndo() = runTest {
        env.server.put(remotePhoto(1), remotePhoto(2), remotePhoto(3))
        val warm = PhotoEdits().with(Adjustment.WARMTH, 0.4).copy(rotation = 1)
        env.edits.save(account, 1, EditRecipe(warm, updatedAt = Instant.ofEpochSecond(T)))
        env.edits.save(account, 3, EditRecipe(PhotoEdits(rotation = 2), updatedAt = Instant.ofEpochSecond(T)))
        val library = viewModel()
        library.state.test {
            awaitUntil { it.photoCount == 3 && !it.sync.running }
            assertTrue(library.canCopyEdits(1))
            assertFalse(library.canCopyEdits(2))
            library.setSelection(setOf(1L))
            library.copyEdits(1)
            awaitUntil { it.canPasteEdits && it.selection.isEmpty() }
            library.setSelection(setOf(2L, 3L))
            library.pasteEditsOnSelection()
            val pasted = awaitUntil { it.pasted != null }
            assertEquals(2, pasted.pasted?.count)
            val two = env.edits.recipe(account.id, 2)!!.edits
            assertEquals(0.4, two[Adjustment.WARMTH], 0.0)
            assertEquals(0, two.rotation)
            val three = env.edits.recipe(account.id, 3)!!.edits
            assertEquals(0.4, three[Adjustment.WARMTH], 0.0)
            assertEquals(2, three.rotation)

            library.undoPaste()
            awaitUntil { it.pasted == null }
            cancelAndIgnoreRemainingEvents()
        }
        // The undo saves in the background.
        val end = System.currentTimeMillis() + UNDO_WAIT_MILLIS
        fun undone() = env.edits.recipe(account.id, 2) == null &&
            env.edits.recipe(account.id, 3)?.edits?.adjustments?.isEmpty() == true
        while (!undone() && System.currentTimeMillis() < end) Thread.sleep(POLL_MILLIS)
        assertNull(env.edits.recipe(account.id, 2))
        assertEquals(PhotoEdits(rotation = 2), env.edits.recipe(account.id, 3)!!.edits)
    }

    @Test
    fun theArchiveListsTheArchivedPhotosAndUnarchives() = runTest {
        env.server.put(remotePhoto(1), remotePhoto(2, path = "/.archive/Photos/IMG_2.jpg"))
        val archive = viewModel()
        archive.setArchive()
        archive.state.test {
            val state = awaitUntil { it.archive && it.photoCount == 1 && !it.sync.running }
            assertEquals(listOf(2L), state.items.filterIsInstance<GridItem.Photo>().map { it.entry.fileId })
            archive.setSelection(setOf(2L))
            archive.archiveSelection()
            val after = awaitUntil { it.archived != null && it.photoCount == 0 }
            assertEquals(true, after.archived?.unarchived)
            cancelAndIgnoreRemainingEvents()
        }
        env.outbox.run(account)
        assertEquals("/.archive/Photos/IMG_2.jpg" to "/Photos/IMG_2.jpg", env.files.moves.single())
    }

    /** A tag (TG-3) shows its photos from any folder; "Remove tag" takes them out through the outbox. */
    @Test
    fun aTagShowsItsPhotosAndRemovesTheTag() = runTest {
        env.tagService.put(
            RemoteTag(4, "Beach"),
            remotePhoto(7, path = "/Other/a.jpg"),
            remotePhoto(8, path = "/Other/b.jpg"),
        )
        env.tags.refreshList(account)
        val viewModel = viewModel()
        viewModel.setTag(4)
        viewModel.state.test {
            val state = awaitUntil { it.photoCount == 2 && !it.sync.running && it.tag != null }
            assertEquals("Beach", state.tag?.name)
            viewModel.setSelection(setOf(7L))
            viewModel.removeSelectionFromTag()
            awaitUntil { it.photoCount == 1 }
            cancelAndIgnoreRemainingEvents()
        }
        env.outbox.run(account)
        assertEquals(setOf(8L), env.tagService.members[4L])
    }

    /** A person (PE-3) shows their photos from any folder, read from Recognize, and they stay offline. */
    @Test
    fun aPersonShowsTheirPhotos() = runTest {
        val anna = env.peopleService.put(
            "Anna",
            remotePhoto(7, path = "/Other/a.jpg"),
            remotePhoto(8, path = "/Other/b.jpg"),
        )
        env.people.refreshList(account)
        val viewModel = viewModel()
        viewModel.setPerson(anna)
        viewModel.state.test {
            val state = awaitUntil { it.photoCount == 2 && !it.sync.running }
            assertEquals(anna, state.personId)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals("faces Anna", env.peopleService.requests.last())
    }
}
