/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.shortcuts

import android.content.Context
import com.nextcloud.photos.core.backup.BackupAvailability
import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.people.PeopleRepository
import com.nextcloud.photos.core.data.places.PlaceRepository
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.domain.links.DeepLinks
import com.nextcloud.photos.core.domain.shortcuts.RecentAlbum
import com.nextcloud.photos.core.domain.shortcuts.RecentAlbums
import com.nextcloud.photos.core.domain.shortcuts.SystemSearchContent
import com.nextcloud.photos.core.domain.shortcuts.SystemSearchEntry
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.model.Place
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the launcher shortcuts and the system's search in line with the app (SPEC §7.23), from the app's start on:
 * - **System search** (AppSearch) has the albums, named people and places of the account shown, written again when
 *   they change; other accounts keep what they had when they were shown last (as iOS's Spotlight domains). While app
 *   lock is on, every account's items are removed (SPEC §12), and they come back for the account shown when it is
 *   turned off.
 * - **Launcher shortcuts**: Search, On this day, Back up now (while the backup engine runs) and the recently opened
 *   albums by their current names, none of them while app lock is on; pinned album shortcuts are renamed with their
 *   album and say only "Album" while app lock is on.
 */
@Singleton
class SystemSurfaces @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val accounts: AccountRepository,
    private val library: SurfaceLibrary,
    private val backup: BackupAvailability,
    private val recents: RecentAlbumStore,
    private val launcher: LauncherShortcuts,
    private val index: SystemSearchIndex,
) {
    private val appLock: Flow<Boolean> get() = settings.settings.map { it.appLock }.distinctUntilChanged()

    fun start(scope: CoroutineScope) {
        scope.launch { indexAccountShown() }
        scope.launch { publishShortcuts() }
    }

    @OptIn(FlowPreview::class)
    private suspend fun indexAccountShown() {
        combine(appLock, accounts.currentAccount.distinctUntilChangedBy { it?.id }) { locked, account ->
            locked to
                account
        }
            .collectLatest { (locked, account) ->
                if (locked) {
                    accounts.accounts.first().forEach { index.remove(it.id) }
                    return@collectLatest
                }
                if (account == null) return@collectLatest
                combine(
                    library.albums(account.id),
                    library.people(account.id),
                    library.places(account.id),
                ) { albums, people, places ->
                    SystemSearchContent.entries(albums, people, places, appLockEnabled = false)
                }.distinctUntilChanged().debounce(INDEX_DELAY_MS).collect { entries ->
                    index.replace(account.id, entries.map { item(account, it) })
                }
            }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun publishShortcuts() {
        combine(appLock, accounts.accounts, backup.enabled, recents.recents) { locked, all, backup, recent ->
            Inputs(locked, all, backup, recent)
        }.flatMapLatest { inputs ->
            val pinned = launcher.pinnedAlbums()
            val wanted = (inputs.recent.map { AccountId(it.account) } + pinned.map { it.first }).toSet()
            val shown = inputs.accounts.filter { it.id in wanted }
            albumsOf(shown).map { known ->
                fun find(account: AccountId, id: Long): AlbumShortcut? {
                    val owner = shown.firstOrNull { it.id == account } ?: return null
                    return known[account]?.firstOrNull { it.id == id }?.let { AlbumShortcut(owner, it) }
                }
                val recentAlbums = if (inputs.locked) {
                    emptyList()
                } else {
                    inputs.recent.mapNotNull { find(AccountId(it.account), it.albumId) }
                }
                Published(
                    LauncherState(inputs.accounts.isNotEmpty(), inputs.backup, recentAlbums),
                    pinned.mapNotNull { (account, id) -> find(account, id) },
                    inputs.locked,
                )
            }
        }.distinctUntilChangedBy(Published::key).collect { published ->
            launcher.publish(published.state)
            launcher.updatePinned(published.pinned, published.locked)
        }
    }

    private fun albumsOf(accounts: List<Account>): Flow<Map<AccountId, List<Album>>> = if (accounts.isEmpty()) {
        flowOf(emptyMap())
    } else {
        combine(accounts.map { account -> library.albums(account.id).map { account.id to it } }) { it.toMap() }
    }

    private fun item(account: Account, entry: SystemSearchEntry): SearchItem {
        val kind = when (entry.kind) {
            SystemSearchEntry.Kind.ALBUM -> R.string.search_kind_album
            SystemSearchEntry.Kind.PERSON -> R.string.search_kind_person
            SystemSearchEntry.Kind.PLACE -> R.string.search_kind_place
        }
        val description = listOfNotNull(context.getString(kind), entry.detail).joinToString(" · ")
        return SearchItem(DeepLinks.url(entry.link, account), entry.kind.name.lowercase(), entry.title, description)
    }

    private data class Inputs(
        val locked: Boolean,
        val accounts: List<Account>,
        val backup: Boolean,
        val recent: List<RecentAlbum>,
    )

    private data class Published(val state: LauncherState, val pinned: List<AlbumShortcut>, val locked: Boolean) {
        /**
         * What the shortcuts show: a new photo in an album does not change them (the launcher limits how often an
         * app in the background may set its shortcuts).
         */
        fun key(): List<Any> {
            fun names(albums: List<AlbumShortcut>) =
                albums.map { listOf(it.account.id, it.album.id, it.album.name, it.album.sharedWithMe) }
            return listOf(state.signedIn, state.backup, names(state.recentAlbums), names(pinned), locked)
        }
    }

    private companion object {
        /** A sync changes the library in steps; the index is written once they settled. */
        const val INDEX_DELAY_MS = 2_000L
    }
}

/** The collections the shortcuts and the system's search show, from the account's library database. */
interface SurfaceLibrary {
    fun albums(account: AccountId): Flow<List<Album>>

    fun people(account: AccountId): Flow<List<Person>>

    /** Places of photos in the library that are not archived. */
    fun places(account: AccountId): Flow<List<Place>>
}

class RepositorySurfaceLibrary @Inject constructor(
    private val albums: AlbumRepository,
    private val people: PeopleRepository,
    private val places: PlaceRepository,
) : SurfaceLibrary {
    override fun albums(account: AccountId) = albums.albums(account)

    override fun people(account: AccountId) = people.people(account)

    override fun places(account: AccountId) = places.indexPlaces(account)
}

/** Removing an account (SPEC §4.3): its system search items, recent albums and album shortcuts go. */
class ShortcutsAccountCleanup @Inject constructor(
    private val index: SystemSearchIndex,
    private val recents: RecentAlbumStore,
    private val launcher: LauncherShortcuts,
) : AccountCleanup {
    override suspend fun cleanUp(accountId: AccountId) {
        index.remove(accountId)
        recents.update { RecentAlbums.withoutAccount(it, accountId.value) }
        launcher.forget(accountId)
    }
}
