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
import com.nextcloud.photos.core.testing.FakeFileIdLookupService
import com.nextcloud.photos.core.testing.FakeSharedFileService
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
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

/**
 * Recipes of photos deleted for good are removed after a sync of the whole library (as iOS `OrphanRecipesTests`, iOS
 * SPEC §22.5.3); recipes of photos in the trash bin, moved elsewhere, changed meanwhile or not sent yet never are.
 */
@RunWith(AndroidJUnit4::class)
class OrphanRecipesTest {
    private val accounts = FakeAccountRepository()
    private val files = FakeSharedFileService()
    private val lookup = FakeFileIdLookupService()
    private val t0 = Instant.ofEpochSecond(1_800_000_000)
    private val day = 86_400L
    private var now = t0
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId?): Clock = this

        override fun instant(): Instant = now
    }
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "orphans", "O", OwnCredentials("orphans", "pw")))
    }

    /** A library with recipes for these photos, all on the server. */
    private suspend fun TestScope.library(vararg fileIds: Long): EditLibrary {
        val library = EditLibrary(
            AccountStorage(ApplicationProvider.getApplicationContext()),
            AccountCredentialsProvider(accounts),
            files,
            clock,
            this,
            StandardTestDispatcher(testScheduler),
        )
        fileIds.forEach { library.save(account, it, EditRecipe(PhotoEdits().with(Adjustment.EXPOSURE, 0.5), t0)) }
        advanceUntilIdle()
        return library
    }

    private suspend fun EditLibrary.look(at: Long, indexed: Set<Long> = emptySet()): OrphanReport {
        now = t0.plusSeconds(at)
        return removeOrphans(account, lookup, CANARY) { ids -> ids.intersect(indexed) }
    }

    private fun onServer(fileId: Long) = files.text(EditRecipe.path(fileId))

    @Test
    fun onlyThePhotoGoneEverywhereLosesItsRecipeAfterTheGracePeriod() = runTest {
        // 1 in the index, 2 moved out of the timeline folders, 3 in the trash bin, 4 deleted for good.
        val library = library(1, 2, 3, 4)
        lookup.existing = setOf(2, CANARY)
        lookup.trashed = setOf(3)
        var report = library.look(0, indexed = setOf(1))
        assertEquals(3, report.candidates)
        assertEquals(1, report.waiting)
        assertTrue(report.removed.isEmpty())
        assertNotNull(onServer(4))
        // The index's photos are not asked about; the canary is in every search.
        assertEquals(listOf(listOf(2L, 3L, 4L, CANARY)), lookup.asked)
        // Within a day: not looked at again.
        assertTrue(library.look(3600, setOf(1)).skipped)
        assertTrue(library.look(29 * day, setOf(1)).removed.isEmpty())
        report = library.look(31 * day, setOf(1))
        assertEquals(setOf(4L), report.removed)
        assertNull(onServer(4))
        assertNull(library.recipe(account.id, 4))
        listOf(1L, 2L, 3L).forEach {
            assertNotNull(onServer(it))
            assertNotNull(library.recipe(account.id, it))
        }
        assertTrue(files.calls.any { it.startsWith("delete ${EditRecipe.path(4)} v") })
    }

    @Test
    fun aPhotoRestoredFromTheTrashInBetweenStartsOver() = runTest {
        val library = library(5)
        lookup.existing = setOf(CANARY)
        library.look(0)
        lookup.existing = setOf(5, CANARY)
        library.look(2 * day)
        lookup.existing = setOf(CANARY)
        library.look(4 * day)
        val report = library.look(31 * day)
        assertTrue(report.removed.isEmpty())
        assertEquals(1, report.waiting)
        assertNotNull(onServer(5))
    }

    @Test
    fun anUnansweredLookRemovesNothingAndKeepsTheMarks() = runTest {
        val library = library(6)
        lookup.existing = setOf(CANARY)
        library.look(0)
        lookup.fails = true
        assertTrue(library.look(31 * day).removed.isEmpty())
        assertNotNull(onServer(6))
        // The next day the server answers: the mark from the first look still counts.
        lookup.fails = false
        assertEquals(setOf(6L), library.look(32 * day).removed)
    }

    /** A search that does not find the canary cannot be trusted: nothing is removed. */
    @Test
    fun withoutTheCanaryNothingIsRemoved() = runTest {
        val library = library(7)
        library.look(0)
        val report = library.look(31 * day)
        assertTrue(report.removed.isEmpty())
        assertNotNull(onServer(7))
        assertEquals(0, lookup.trashLooks)
    }

    @Test
    fun aRecipeChangedOrNotYetSentIsKept() = runTest {
        val library = library(8)
        lookup.existing = setOf(CANARY)
        library.look(0)
        // Another device changed the recipe on the server since this one read it: the DELETE's If-Match fails.
        files.put(EditRecipe.path(8), EditRecipe(PhotoEdits().with(Adjustment.CONTRAST, 1.2), t0).encode())
        var report = library.look(31 * day)
        assertTrue(report.removed.isEmpty())
        assertNotNull(onServer(8))
        // A recipe saved here while offline is not looked at.
        files.failure = NetworkException(NetworkFailure.UNREACHABLE, "offline")
        library.save(account, 9, EditRecipe(PhotoEdits().with(Adjustment.EXPOSURE, 0.2), t0))
        advanceUntilIdle()
        files.failure = null
        report = library.look(70 * day)
        assertFalse(9L in report.removed)
        assertNotNull(library.recipe(account.id, 9))
    }

    @Test
    fun noCandidatesNoQuestions() = runTest {
        val library = library(10)
        val report = library.look(0, indexed = setOf(10))
        assertEquals(OrphanReport(candidates = 0), report)
        assertTrue(lookup.asked.isEmpty())
        assertEquals(0, lookup.trashLooks)
    }

    private companion object {
        const val CANARY = 1000L
    }
}
