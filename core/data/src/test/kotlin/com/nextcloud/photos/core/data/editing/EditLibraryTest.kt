/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.editing

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.domain.editing.Adjustment
import com.nextcloud.photos.core.domain.editing.EditRecipe
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeSharedFileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** Recipes synced with `/.nextcloud-photos/edits/<fileId>.json` as iOS `EditLibrary` (EDIT-FORMAT.md §2). */
@RunWith(AndroidJUnit4::class)
class EditLibraryTest {
    private val accounts = FakeAccountRepository()
    private val files = FakeSharedFileService()
    private val now = Instant.ofEpochSecond(1_800_000_000)
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private lateinit var account: Account
    private val path = EditRecipe.path(FILE_ID)

    @Before
    fun setUp() = runTest {
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "edit", "Edit", OwnCredentials("edit", "pw")))
    }

    // The test's own scope: advanceUntilIdle runs the background syncs, and the test waits for them.
    private fun TestScope.library(scope: CoroutineScope = this) = EditLibrary(
        AccountStorage(ApplicationProvider.getApplicationContext()),
        AccountCredentialsProvider(accounts),
        files,
        clock,
        scope,
        StandardTestDispatcher(testScheduler),
    )

    private fun recipe(exposure: Double, at: Instant = now) =
        EditRecipe(PhotoEdits().with(Adjustment.EXPOSURE, exposure), updatedAt = at)

    private fun onServer() = files.text(path)?.let(EditRecipe::decodeOrNull)

    @Test
    fun aSavedEditShowsAtOnceAndGoesUp() = runTest {
        val library = library()
        library.save(account, FILE_ID, recipe(0.5))
        assertEquals(0.5, library.recipes(account.id).first()[FILE_ID]!!.edits[Adjustment.EXPOSURE], 0.0)
        advanceUntilIdle()
        // A new recipe is written with If-None-Match: *.
        assertTrue(files.calls.toString(), "write $path new" in files.calls)
        assertEquals(0.5, onServer()!!.edits[Adjustment.EXPOSURE], 0.0)
        assertEquals(0, library.pendingCount(account.id))
        // The next change replaces exactly that version.
        val etag = files.files[path]!!.etag
        library.save(account, FILE_ID, recipe(0.7))
        advanceUntilIdle()
        assertTrue("write $path $etag" in files.calls)
        assertEquals(0.7, onServer()!!.edits[Adjustment.EXPOSURE], 0.0)
    }

    @Test
    fun anotherDevicesEditsArePulled() = runTest {
        val library = library()
        files.put(path, recipe(1.0).encode())
        files.put(EditRecipe.path(OTHER_ID), EditRecipe(PhotoEdits(rotation = 1)).encode())
        files.put("${EditRecipe.FOLDER}/notes.txt", "hello")
        library.sync(account)
        val recipes = library.recipes(account.id).first()
        assertEquals(setOf(FILE_ID, OTHER_ID), recipes.keys)
        assertEquals(1, recipes[OTHER_ID]!!.edits.rotation)
        // An unchanged folder is not listed again.
        files.calls.clear()
        library.sync(account)
        assertEquals(listOf("etag ${EditRecipe.FOLDER}"), files.calls)
        // Reverted on another device: gone here too.
        files.remove(EditRecipe.path(OTHER_ID))
        library.sync(account)
        assertEquals(setOf(FILE_ID), library.recipes(account.id).first().keys)
    }

    /** 412: the edit the user made later wins, whichever device it is on. */
    @Test
    fun theLaterEditWinsAConflict() = runTest {
        val library = library()
        library.save(account, FILE_ID, recipe(0.5))
        advanceUntilIdle()
        // Another device saves an older edit (made earlier, sent later): ours stays.
        files.put(path, recipe(-1.0, now.minusSeconds(60)).encode())
        library.save(account, FILE_ID, recipe(0.6))
        advanceUntilIdle()
        assertEquals(0.6, onServer()!!.edits[Adjustment.EXPOSURE], 0.0)
        // Another device saved a later edit: theirs is taken, ours is not written.
        files.put(path, recipe(1.5, now.plusSeconds(60)).encode())
        library.save(account, FILE_ID, recipe(0.2))
        advanceUntilIdle()
        assertEquals(1.5, onServer()!!.edits[Adjustment.EXPOSURE], 0.0)
        assertEquals(1.5, library.recipe(account.id, FILE_ID)!!.edits[Adjustment.EXPOSURE], 0.0)
        assertEquals(0, library.pendingCount(account.id))
    }

    @Test
    fun revertDeletesTheVersionItKnows() = runTest {
        val library = library()
        library.save(account, FILE_ID, recipe(0.5))
        advanceUntilIdle()
        val etag = files.files[path]!!.etag
        library.revert(account, FILE_ID)
        assertNull(library.recipe(account.id, FILE_ID))
        advanceUntilIdle()
        assertTrue("delete $path $etag" in files.calls)
        assertNull(files.files[path])
        // A recipe that changes nothing is a revert.
        library.save(account, FILE_ID, recipe(0.3))
        advanceUntilIdle()
        library.save(account, FILE_ID, EditRecipe(updatedAt = now))
        advanceUntilIdle()
        assertNull(files.files[path])
    }

    @Test
    fun offlineChangesWaitForTheNextSync() = runTest {
        val library = library()
        files.failure = NetworkException(NetworkFailure.UNREACHABLE)
        library.save(account, FILE_ID, recipe(0.5))
        advanceUntilIdle()
        assertEquals(1, library.pendingCount(account.id))
        assertEquals(0.5, library.recipe(account.id, FILE_ID)!!.edits[Adjustment.EXPOSURE], 0.0)
        files.failure = null
        library.sync(account)
        assertEquals(0.5, onServer()!!.edits[Adjustment.EXPOSURE], 0.0)
        assertEquals(0, library.pendingCount(account.id))
    }

    /** A recipe of a newer format is kept, not applied, and not overwritten by a sync. */
    @Test
    fun aNewerFormatIsKeptButNotShown() = runTest {
        val library = library()
        val newer = """{"format": "nextcloud-photos-edit", "version": 9, "geometry": {"rotation": 1}}"""
        files.put(path, newer)
        library.sync(account)
        assertEquals(StoredEdit.NewerFormat(9), library.stored(account.id, FILE_ID))
        assertNull(library.recipe(account.id, FILE_ID))
        assertEquals(newer, files.text(path))
    }

    /** The recipes survive a restart of the app (kept in the account's files). */
    @Test
    fun recipesAreKeptOnTheDevice() = runTest {
        files.failure = NetworkException(NetworkFailure.UNREACHABLE)
        library().save(account, FILE_ID, recipe(0.4))
        advanceUntilIdle()
        val again = library()
        assertEquals(0.4, again.recipes(account.id).first()[FILE_ID]!!.edits[Adjustment.EXPOSURE], 0.0)
        assertEquals(1, again.pendingCount(account.id))
    }

    private companion object {
        const val FILE_ID = 4711L
        const val OTHER_ID = 42L
    }
}
