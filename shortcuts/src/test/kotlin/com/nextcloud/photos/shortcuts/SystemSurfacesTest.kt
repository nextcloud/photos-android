/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.shortcuts

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.backup.BackupAvailability
import com.nextcloud.photos.core.domain.shortcuts.RecentAlbum
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.model.Place
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeSettingsRepository
import com.nextcloud.photos.core.testing.testAccount
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Launcher shortcuts and the system's search follow the app, its accounts and app lock (SPEC §7.23, §12). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class SystemSurfacesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val alice = testAccount(1)
    private val bob = testAccount(2)
    private val accounts = FakeAccountRepository(listOf(alice, bob))
    private val settings = FakeSettingsRepository()
    private val library = FakeLibrary()
    private val index = FakeIndex()
    private val recents = FakeRecents()
    private val backup = FakeBackup()
    private val launcher = LauncherShortcuts(context, recents)

    @After
    fun tearDown() {
        ShortcutManagerCompat.removeAllDynamicShortcuts(context)
    }

    /** Background coroutines run only as virtual time passes; past the index's delay. */
    private fun TestScope.settle() {
        advanceTimeBy(SETTLE_MILLIS)
        runCurrent()
    }

    private fun TestScope.start() {
        SystemSurfaces(context, settings, accounts, library, backup, recents, launcher, index).start(backgroundScope)
        settle()
    }

    private fun dynamic(): List<ShortcutInfoCompat> =
        ShortcutManagerCompat.getDynamicShortcuts(context).sortedBy { it.rank }

    @Test
    fun searchAndOnThisDayAndBackUpWhileTheEngineRuns() = runTest {
        start()
        assertEquals(listOf(LauncherShortcuts.SEARCH, LauncherShortcuts.ON_THIS_DAY), dynamic().map { it.id })
        assertEquals("nc-photos://search?q=", dynamic().first().intent.dataString)
        assertEquals("nc-photos://onthisday", dynamic()[1].intent.dataString)
        backup.on.value = true
        settle()
        val backUp = dynamic().last()
        assertEquals(LauncherShortcuts.BACK_UP_NOW, backUp.id)
        assertEquals(ShortcutIntents.BACK_UP_NOW, backUp.intent.action)
    }

    @Test
    fun recentAlbumsByTheirCurrentNameNewestFirst() = runTest {
        library.albums.value = mapOf(alice.id to listOf(Album(1, "Lisbon"), Album(2, "Porto")))
        start()
        launcher.opened(alice, Album(1, "Lisbon"))
        launcher.opened(alice, Album(2, "Porto"))
        settle()
        val albums = dynamic().drop(2)
        assertEquals(listOf("Porto", "Lisbon"), albums.map { it.shortLabel.toString() })
        assertEquals(LauncherShortcuts.albumId(alice.id, 2), albums.first().id)
        assertEquals(Intent.ACTION_VIEW, albums.first().intent.action)
        assertTrue(albums.first().intent.dataString!!.endsWith("/album/Porto"))
        // Renamed: the shortcut follows; gone: the shortcut goes.
        library.albums.value = mapOf(alice.id to listOf(Album(2, "Porto 2025")))
        settle()
        assertEquals(listOf("Porto 2025"), dynamic().drop(2).map { it.shortLabel.toString() })
    }

    @Test
    fun appLockHidesTheAlbumsAndEmptiesTheSystemSearch() = runTest {
        library.albums.value = mapOf(alice.id to listOf(Album(1, "Lisbon")))
        library.people.value = listOf(Person(1, "Carol", count = 2))
        library.places.value = listOf(Place("Porto", itemCount = 1, countryCode = "PT"))
        recents.update { listOf(RecentAlbum(alice.id.value, 1)) }
        start()
        val items = index.items.getValue(alice.id)
        assertEquals(listOf("album", "person", "place"), items.map { it.kind })
        assertEquals(listOf("Lisbon", "Carol", "Porto"), items.map { it.name })
        assertTrue(items.first().url.startsWith("nc-photos://"))
        assertTrue(items.first().url.endsWith("/album/Lisbon"))
        assertEquals(3, dynamic().size)

        settings.settings.update { it.copy(appLock = true) }
        settle()
        assertFalse(alice.id in index.items)
        assertEquals(setOf(alice.id, bob.id), index.removed.toSet())
        assertEquals(listOf(LauncherShortcuts.SEARCH, LauncherShortcuts.ON_THIS_DAY), dynamic().map { it.id })

        settings.settings.update { it.copy(appLock = false) }
        settle()
        assertEquals(3, index.items.getValue(alice.id).size)
        assertEquals(3, dynamic().size)
    }

    @Test
    fun theAccountShownIsIndexedAndOthersKeepTheirItems() = runTest {
        library.albums.value = mapOf(alice.id to listOf(Album(1, "Lisbon")), bob.id to listOf(Album(5, "Berlin")))
        start()
        accounts.setCurrent(bob.id)
        settle()
        assertEquals(listOf("Lisbon"), index.items.getValue(alice.id).map { it.name })
        assertEquals(listOf("Berlin"), index.items.getValue(bob.id).map { it.name })
    }

    @Test
    fun removingAnAccountForgetsItsItemsAndAlbums() = runTest {
        library.albums.value = mapOf(alice.id to listOf(Album(1, "Lisbon")))
        start()
        launcher.opened(alice, Album(1, "Lisbon"))
        settle()
        ShortcutsAccountCleanup(index, recents, launcher).cleanUp(alice.id)
        settle()
        assertTrue(alice.id in index.removed)
        assertEquals(emptyList<RecentAlbum>(), recents.value.value)
        assertTrue(dynamic().none { LauncherShortcuts.albumOf(it.id) != null })
    }

    @Test
    fun noShortcutsWithoutAnAccount() = runTest {
        val signedOut = FakeAccountRepository()
        SystemSurfaces(context, settings, signedOut, library, backup, recents, launcher, index).start(backgroundScope)
        settle()
        assertTrue(dynamic().isEmpty())
    }

    @Test
    fun albumShortcutIds() {
        val id = LauncherShortcuts.albumId(AccountId("1b2c-3d"), 42)
        assertEquals(AccountId("1b2c-3d") to 42L, LauncherShortcuts.albumOf(id))
        assertEquals(null, LauncherShortcuts.albumOf(LauncherShortcuts.SEARCH))
        assertTrue(AppSearchIndex.databaseName(AccountId("x")).matches(Regex("account-[0-9a-f]{64}")))
    }

    private companion object {
        const val SETTLE_MILLIS = 5_000L
    }

    private class FakeLibrary : SurfaceLibrary {
        val albums = MutableStateFlow<Map<AccountId, List<Album>>>(emptyMap())
        val people = MutableStateFlow<List<Person>>(emptyList())
        val places = MutableStateFlow<List<Place>>(emptyList())

        override fun albums(account: AccountId): Flow<List<Album>> = albums.map { it[account].orEmpty() }

        override fun people(account: AccountId): Flow<List<Person>> = people

        override fun places(account: AccountId): Flow<List<Place>> = places
    }

    private class FakeIndex : SystemSearchIndex {
        val items = mutableMapOf<AccountId, List<SearchItem>>()
        val removed = mutableListOf<AccountId>()

        override suspend fun replace(account: AccountId, items: List<SearchItem>) {
            this.items[account] = items
        }

        override suspend fun remove(account: AccountId) {
            items.remove(account)
            removed += account
        }
    }

    private class FakeRecents : RecentAlbumStore {
        val value = MutableStateFlow<List<RecentAlbum>>(emptyList())
        override val recents: Flow<List<RecentAlbum>> = value

        override suspend fun update(change: (List<RecentAlbum>) -> List<RecentAlbum>) = value.update(change)
    }

    private class FakeBackup : BackupAvailability {
        val on = MutableStateFlow(false)
        override val developerSwitch = false
        override val enabled: Flow<Boolean> = on
        override val developerEngine: Flow<Boolean> = MutableStateFlow(false)

        override suspend fun setDeveloperEngine(on: Boolean) = Unit
    }
}
