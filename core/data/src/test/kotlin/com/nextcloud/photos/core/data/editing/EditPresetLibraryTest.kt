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
import com.nextcloud.photos.core.domain.editing.EditPreset
import com.nextcloud.photos.core.domain.editing.EditPresetFile
import com.nextcloud.photos.core.domain.editing.EditRecipe
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeSharedFileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** The user's presets synced with `/.nextcloud-photos/edit-presets.json` as iOS `EditPresetLibrary` (§5). */
@RunWith(AndroidJUnit4::class)
class EditPresetLibraryTest {
    private val accounts = FakeAccountRepository()
    private val files = FakeSharedFileService()
    private val path = EditPresetFile.PATH
    private var now = Instant.parse("2026-12-09T12:00:00.250Z")
    private val clock = object : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant() = now
    }
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "preset", "Preset", OwnCredentials("p", "pw")))
        File(AccountStorage(ApplicationProvider.getApplicationContext()).filesDir(account.id), "edit-presets.json")
            .delete()
    }

    private fun TestScope.library(scope: CoroutineScope = this) = EditPresetLibrary(
        AccountStorage(ApplicationProvider.getApplicationContext()),
        AccountCredentialsProvider(accounts),
        files,
        clock,
        scope,
        StandardTestDispatcher(testScheduler),
    )

    private fun preset(id: String, name: String, warmth: Double = 0.3) =
        EditPreset(id, name, EditRecipe(PhotoEdits().with(Adjustment.WARMTH, warmth)), now)

    private fun onServer() = files.text(path)?.let(EditPresetFile::decode).orEmpty()

    @Test
    fun aSavedPresetGoesUpAndShowsAtOnce() = runTest {
        val library = library()
        library.save(account, preset("A", "Evening"))
        assertEquals(listOf("Evening"), library.presets(account.id).first().map { it.name })
        advanceUntilIdle()
        assertTrue(files.calls.toString(), "write $path new" in files.calls)
        assertEquals(listOf("Evening"), onServer().map { it.name })
        // Dates with milliseconds, as the iOS app writes them.
        assertTrue(files.text(path)!!.contains("2026-12-09T12:00:00.250Z"))
    }

    @Test
    fun presetsOfAnotherDeviceArriveAndARemovalReachesIt() = runTest {
        files.put(path, EditPresetFile.encode(listOf(preset("B", "From the iPhone"))))
        val library = library()
        library.sync(account)
        assertEquals(listOf("From the iPhone"), library.presets(account.id).first().map { it.name })
        now = now.plusSeconds(1)
        library.delete(account, "B")
        advanceUntilIdle()
        assertTrue(library.presets(account.id).first().isEmpty())
        // The removal stays in the file, so the iPhone removes it too.
        assertTrue(onServer().single().deleted)
    }

    /** Both devices changed presets meanwhile (412): merged preset by preset, nothing is lost. */
    @Test
    fun concurrentChangesAreMerged() = runTest {
        val library = library()
        library.save(account, preset("A", "Mine"))
        advanceUntilIdle()
        // Another device adds one; this one adds another before it has seen that.
        val theirs = onServer() + preset("C", "Theirs")
        files.put(path, EditPresetFile.encode(theirs))
        now = now.plusSeconds(2)
        library.save(account, preset("D", "Also mine"))
        advanceUntilIdle()
        assertEquals(setOf("Mine", "Theirs", "Also mine"), onServer().map { it.name }.toSet())
        assertEquals(setOf("Mine", "Theirs", "Also mine"), library.presets(account.id).first().map { it.name }.toSet())
    }

    @Test
    fun nothingIsReadWhenTheFileDidNotChange() = runTest {
        files.put(path, EditPresetFile.encode(listOf(preset("B", "Kept"))))
        val library = library()
        library.sync(account)
        files.calls.clear()
        library.sync(account)
        assertEquals(listOf("etag $path"), files.calls)
    }
}
