/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumPhotos
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.media.AccountHttp
import com.nextcloud.photos.core.data.memories.MemoriesRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.tv.home.TvShelf
import com.nextcloud.photos.tv.home.TvTarget
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import javax.inject.Inject

/** What a grid or the viewer of the TV shows: a memory's, an album's or a shelf's photos (SPEC §9, iOS TV-3). */
data class TvCollection(
    val target: TvTarget,
    val memory: Memory? = null,
    val album: Album? = null,
    val photos: List<TimelineEntry> = emptyList(),
    val loaded: Boolean = false,
)

/** A video to play: its WebDAV URL and the account's client, from [startMillis]. */
class TvVideo(
    val url: String,
    val client: OkHttpClient,
    val fileId: Long,
    val etag: String,
    val captureTime: Long,
    val startMillis: Long = 0,
)

@HiltViewModel
class TvCollectionViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val library: LibraryRepository,
    private val memories: MemoriesRepository,
    private val albums: AlbumRepository,
    private val albumPhotos: AlbumPhotos,
    private val http: AccountHttp,
) : ViewModel() {
    private val target = MutableStateFlow<TvTarget?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<TvCollection?> = combine(target.filterNotNull(), accounts.currentAccount.filterNotNull()) {
            target,
            account,
        ->
        target to account
    }.flatMapLatest { (target, account) -> collection(target, account) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MILLIS), null)

    fun show(target: TvTarget) {
        if (this.target.value == target) return
        this.target.value = target
        if (target is TvTarget.Album) {
            // Shared albums' photos that are not in the user's own index come from the album (iOS `albumMedia`).
            viewModelScope.launch {
                accounts.currentAccount.first()?.let { runCatching { albums.refreshContent(it, target.id) } }
            }
        }
    }

    /** Where and when a photo was taken, its caption and name: for the viewer's info. */
    suspend fun details(fileId: Long): MediaItem? =
        accounts.currentAccount.first()?.let { library.items(it.id, listOf(fileId)).firstOrNull() }

    /** Where a video streams from, with the account's HTTP client. */
    suspend fun video(entry: TimelineEntry): TvVideo? = accounts.currentAccount.first()?.let { account ->
        TvVideo(http.davUrl(account, entry.path), http.client(account), entry.fileId, entry.etag, entry.captureTime)
    }

    /** A video of the index by its file id (a Watch Next card), from [startMillis]; null when it is gone. */
    suspend fun video(fileId: Long, startMillis: Long): TvVideo? = accounts.currentAccount.first()?.let { account ->
        val item = library.items(account.id, listOf(fileId)).firstOrNull()?.takeIf { it.kind == MediaKind.VIDEO }
            ?: return null
        TvVideo(http.davUrl(account, item.path), http.client(account), fileId, item.etag, item.captureTime, startMillis)
    }

    private fun collection(target: TvTarget, account: Account): Flow<TvCollection> = when (target) {
        is TvTarget.Memory -> combine(
            memories.memory(account.id, target.id),
            memories.timeline(account.id, target.id),
        ) { memory, photos -> TvCollection(target, memory = memory, photos = photos, loaded = true) }

        is TvTarget.Album -> combine(
            albums.album(account.id, target.id),
            albumPhotos.timeline(account.id, target.id),
        ) { album, photos -> TvCollection(target, album = album, photos = photos, loaded = true) }

        is TvTarget.All -> shelf(account, target.shelf).map { TvCollection(target, photos = it, loaded = true) }

        is TvTarget.Photo -> shelf(account, target.shelf).map {
            TvCollection(TvTarget.All(target.shelf), photos = it, loaded = true)
        }

        is TvTarget.Search -> library.searchTimeline(account.id, SearchFilter.decode(target.filters).orEmpty())
            .map { TvCollection(target, photos = it, loaded = true) }
    }

    private fun shelf(account: Account, shelf: TvShelf): Flow<List<TimelineEntry>> = when (shelf) {
        TvShelf.FAVORITES -> library.timeline(account.id, TimelineFilter.FAVORITES)
        TvShelf.RECENT -> library.timeline(account.id, TimelineFilter.ALL)
    }

    private companion object {
        const val STOP_MILLIS = 5_000L
    }
}
