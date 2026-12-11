/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.data.library.SyncReason
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.data.memories.MemoriesRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.network.AppPasswordService
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.tv.slideshow.TvSettingsStore
import com.nextcloud.photos.tv.slideshow.TvSlideshowSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The TV's Home (SPEC §9, as iOS TV-2): shelves of memories, favourites, albums, shared albums and recent photos. */
data class TvHomeUiState(
    val account: Account? = null,
    /** Every account on this TV, oldest first (Settings › Accounts). */
    val accounts: List<Account> = listOfNotNull(account),
    val memories: List<Memory> = emptyList(),
    val favorites: List<TimelineEntry> = emptyList(),
    val albums: List<Album> = emptyList(),
    val sharedAlbums: List<Album> = emptyList(),
    val recent: List<TimelineEntry> = emptyList(),
    val sync: SyncStatus = SyncStatus(),
    val slideshow: TvSlideshowSettings = TvSlideshowSettings(),
    val loaded: Boolean = false,
) {
    /** The family slideshow's album, when one is chosen and still there (the Home banner, TV-6). */
    val familyAlbum: Album? get() = (albums + sharedAlbums).let { all ->
        val id = account?.let { slideshow.familyAlbumId(it.id) }
        all.firstOrNull { it.id == id }
    }

    val isEmpty: Boolean
        get() = memories.isEmpty() && favorites.isEmpty() && albums.isEmpty() && sharedAlbums.isEmpty() &&
            recent.isEmpty()

    companion object {
        /** A shelf shows this many; "Show all" has the rest. */
        const val SHELF_LIMIT = 20

        fun of(
            account: Account,
            memories: List<Memory>,
            favorites: List<TimelineEntry>,
            timeline: List<TimelineEntry>,
            albums: List<Album>,
            sync: SyncStatus,
            slideshow: TvSlideshowSettings,
        ) = TvHomeUiState(
            account = account,
            // Memories in the strip's order: On this day nearest year first, the year in review, trips newest first.
            memories = memories,
            favorites = favorites.take(SHELF_LIMIT),
            albums = albums.filterNot { it.sharedWithMe },
            sharedAlbums = albums.filter { it.sharedWithMe },
            recent = timeline.take(SHELF_LIMIT),
            sync = sync,
            slideshow = slideshow,
            loaded = true,
        )
    }
}

@HiltViewModel
class TvHomeViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val credentials: AccountCredentialsProvider,
    private val appPasswords: AppPasswordService,
    library: LibraryRepository,
    memories: MemoriesRepository,
    private val albums: AlbumRepository,
    private val sync: LibrarySync,
    private val slideshows: TvSettingsStore,
) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<TvHomeUiState> = accounts.currentAccount.distinctUntilChanged { a, b -> a?.id == b?.id }
        .flatMapLatest { account ->
            if (account == null) {
                flowOf(TvHomeUiState(loaded = true))
            } else {
                refresh(account, SyncReason.LAUNCH)
                combine(
                    memories.memories(account.id),
                    library.timeline(account.id, TimelineFilter.FAVORITES),
                    library.timeline(account.id, TimelineFilter.ALL),
                    albums.albums(account.id),
                    sync.status(account.id),
                ) { snapshot, favorites, timeline, albumList, status ->
                    TvHomeUiState.of(
                        account,
                        snapshot.all,
                        favorites,
                        timeline,
                        albumList,
                        status,
                        TvSlideshowSettings(),
                    )
                }.combine(slideshows.settings) { state, slideshow -> state.copy(slideshow = slideshow) }
                    .combine(accounts.accounts) { state, all -> state.copy(accounts = all) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MILLIS), TvHomeUiState())

    /** Settings › Sync Now. */
    fun syncNow() {
        viewModelScope.launch { accounts.currentAccount.first()?.let { refresh(it, SyncReason.SYNC_NOW) } }
    }

    /**
     * Settings › Log Out: the TV's app password is revoked and everything the app keeps of the account removed; the
     * next account is shown, or the login when it was the last.
     */
    fun logOut() {
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val basic = runCatching { credentials.credentials(account) }.getOrNull() as? ClientCredentials.Basic
            if (basic != null && !appPasswords.revoke(basic)) PhotosLog.w(TAG, "App password not revoked")
            accounts.remove(account.id)
            if (accounts.accounts.first().isEmpty()) slideshows.clear() else slideshows.forget(account.id)
        }
    }

    /** Settings › Accounts: the TV shows [id]'s photos from now on. */
    fun switchAccount(id: AccountId) {
        viewModelScope.launch { accounts.setCurrent(id) }
    }

    /** Settings › Time per photo: the next of the offered times. */
    fun nextInterval() =
        slideshows.setInterval(TvSlideshowSettings.nextInterval(slideshows.settings.value.intervalSeconds))

    /** Settings › Show time and date (family slideshow). */
    fun toggleClock() = slideshows.setShowsClock(!slideshows.settings.value.showsClock)

    /** "Use for family slideshow" on an album, or Settings › Family slideshow › None. */
    fun setFamilyAlbum(id: Long?) {
        viewModelScope.launch { accounts.currentAccount.first()?.let { slideshows.setFamilyAlbum(it.id, id) } }
    }

    private fun refresh(account: Account, reason: SyncReason) {
        viewModelScope.launch { sync.sync(account, reason) }
        // Albums are refreshed from the server on load (as iOS).
        viewModelScope.launch { runCatching { albums.refresh(account) } }
    }

    private companion object {
        const val TAG = "TvHome"
        const val STOP_MILLIS = 5_000L
    }
}
