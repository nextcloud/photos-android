/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.tv.browse.TvCollectionViewModel
import com.nextcloud.photos.tv.browse.TvGridScreen
import com.nextcloud.photos.tv.browse.TvVideo
import com.nextcloud.photos.tv.browse.TvVideoPlayer
import com.nextcloud.photos.tv.browse.TvViewer
import com.nextcloud.photos.tv.browse.collectionSubtitle
import com.nextcloud.photos.tv.browse.collectionTitle
import com.nextcloud.photos.tv.channel.TvLink
import com.nextcloud.photos.tv.home.TvHomeActions
import com.nextcloud.photos.tv.home.TvHomeScreen
import com.nextcloud.photos.tv.home.TvHomeViewModel
import com.nextcloud.photos.tv.home.TvTarget
import com.nextcloud.photos.tv.search.TvSearchActions
import com.nextcloud.photos.tv.search.TvSearchScreen
import com.nextcloud.photos.tv.search.TvSearchViewModel
import com.nextcloud.photos.tv.slideshow.TvSlideshow
import com.nextcloud.photos.tv.slideshow.TvSlideshowSource
import com.nextcloud.photos.tv.slideshow.TvSlideshowViewModel
import com.nextcloud.photos.tv.slideshow.playlist
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Home and the screens opened from it; Back goes one screen back (SPEC §9). */
@Composable
fun TvNavigation(
    account: Account,
    link: TvLink? = null,
    onLinkOpened: () -> Unit = {},
    onAddAccount: () -> Unit = {},
) {
    val stack = remember(account.id) { mutableStateListOf<TvRoute>() }
    // A card of the home screen's channel: the memory, or its slideshow at once.
    LaunchedEffect(link) {
        link ?: return@LaunchedEffect
        stack.clear()
        stack += route(link)
        onLinkOpened()
    }
    val saved = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }
    when (val top = stack.lastOrNull()) {
        null -> saved.SaveableStateProvider("home") {
            val home: TvHomeViewModel = hiltViewModel()
            val state by home.state.collectAsStateWithLifecycle()
            TvHomeScreen(
                state,
                TvHomeActions(
                    onOpen = { target ->
                        stack += if (target is TvTarget.Photo) {
                            TvRoute.Viewer(TvTarget.All(target.shelf), target.fileId)
                        } else {
                            TvRoute.Grid(target)
                        }
                    },
                    onSyncNow = home::syncNow,
                    onLogOut = home::logOut,
                    onPlayFamily = { stack += TvRoute.Family },
                    onNextInterval = home::nextInterval,
                    onToggleClock = home::toggleClock,
                    onStopFamily = { home.setFamilyAlbum(null) },
                    onSwitchAccount = home::switchAccount,
                    onAddAccount = onAddAccount,
                ),
            ) {
                val search: TvSearchViewModel = hiltViewModel()
                val searchState by search.state.collectAsStateWithLifecycle()
                TvSearchScreen(
                    searchState,
                    TvSearchActions(
                        onQueryChange = search::setQuery,
                        onCommit = search::commit,
                        onAdd = search::addAll,
                        onSearch = search::search,
                        onRemove = search::remove,
                        onClear = search::clear,
                        onOpen = { chips, fileId ->
                            stack += TvRoute.Viewer(TvTarget.Search(SearchFilter.encode(chips)), fileId)
                        },
                        onPlay = { chips -> stack += TvRoute.Slideshow(TvTarget.Search(SearchFilter.encode(chips))) },
                    ),
                )
            }
        }

        is TvRoute.Grid -> saved.SaveableStateProvider("grid-${top.target}") {
            val collections = collection(top.target)
            val state by collections.state.collectAsStateWithLifecycle()
            val home: TvHomeViewModel = hiltViewModel()
            TvGridScreen(state, onOpen = { stack += TvRoute.Viewer(top.target, it) }) {
                GridActions(
                    album = (top.target as? TvTarget.Album)?.id,
                    onPlay = { stack += TvRoute.Slideshow(top.target) },
                    onUseForFamily = home::setFamilyAlbum,
                )
            }
        }

        is TvRoute.Viewer -> {
            val collections = collection(top.target)
            val state by collections.state.collectAsStateWithLifecycle()
            state?.let { collection ->
                TvViewer(
                    collection.photos,
                    top.fileId,
                    collections::details,
                    onPlayVideo = { video ->
                        scope.launch { collections.video(video)?.let { stack += TvRoute.Video(it) } }
                    },
                    onPlaySlideshow = { stack += TvRoute.Slideshow(top.target, it) },
                )
            }
        }

        is TvRoute.Video -> VideoRoute(top.video)

        is TvRoute.VideoLink -> VideoLinkRoute(top)

        is TvRoute.Slideshow -> SlideshowRoute(top)

        TvRoute.Family -> FamilyRoute(account)
    }
}

/** Where a link of the home screen leads: the channel's memories, the Watch Next row's slideshows and videos. */
private fun route(link: TvLink): TvRoute = when (link) {
    is TvLink.Memory -> {
        val memory = TvTarget.Memory(link.memoryId)
        if (link.play) TvRoute.Slideshow(memory, link.from) else TvRoute.Grid(memory)
    }

    is TvLink.Album -> TvRoute.Slideshow(TvTarget.Album(link.albumId), link.from)

    is TvLink.Video -> TvRoute.VideoLink(link.fileId, link.atMillis)
}

/** A video of a Watch Next card, looked up by its file id. */
@Composable
private fun VideoLinkRoute(route: TvRoute.VideoLink) {
    val collections: TvCollectionViewModel = hiltViewModel(key = "video-link")
    val video by produceState<TvVideo?>(null, route) { value = collections.video(route.fileId, route.atMillis) }
    video?.let { VideoRoute(it) }
}

/** A video full screen; where it stopped goes to the Watch Next row. */
@Composable
private fun VideoRoute(video: TvVideo) {
    val slideshows: TvSlideshowViewModel = hiltViewModel()
    val title = DateFormat.getDateInstance(DateFormat.LONG).format(Date(video.captureTime * MILLIS))
    val description = stringResource(R.string.tv_watch_next_video)
    TvVideoPlayer(video.url, video.client, video.startMillis) { position, duration ->
        slideshows.videoStopped(video, title, description, position, duration)
    }
}

/** A memory's, an album's or a shelf's slideshow (TV-5). */
@Composable
private fun SlideshowRoute(route: TvRoute.Slideshow) {
    val collections = collection(route.target)
    val state by collections.state.collectAsStateWithLifecycle()
    val slideshows: TvSlideshowViewModel = hiltViewModel()
    val settings by slideshows.settings.collectAsStateWithLifecycle()
    val collection = state?.takeIf { it.loaded } ?: return
    val title = collectionTitle(collection)
    val subtitle = collectionSubtitle(collection)
    val source = remember(collection.photos, route.fileId) {
        playlist(title, subtitle, collection.photos, route.fileId)
    }
    // Where it stopped goes to the Watch Next row (memories and albums).
    var step by remember(source) { mutableLongStateOf(source.start) }
    val stills = remember(collection.photos) { collection.photos.filter { it.kind == MediaKind.IMAGE } }
    val description = pluralStringResource(
        R.plurals.tv_watch_next_slideshow,
        stills.size,
        (step % stills.size.coerceAtLeast(1)) + 1,
        stills.size,
    )
    val stopped by rememberUpdatedState { slideshows.slideshowStopped(route.target, title, description, stills, step) }
    DisposableEffect(source) { onDispose { stopped() } }
    TvSlideshow(source, settings.intervalSeconds, onStep = { step = it })
}

/** The family slideshow of the chosen album (TV-6). */
@Composable
private fun FamilyRoute(account: Account) {
    val slideshows: TvSlideshowViewModel = hiltViewModel()
    val settings by slideshows.settings.collectAsStateWithLifecycle()
    val family = settings.familyAlbumId(account.id)
    val source by produceState<TvSlideshowSource?>(null, account.id, family) {
        value = family?.let { slideshows.family(account, it) }
    }
    source?.let {
        TvSlideshow(it, settings.intervalSeconds, clock = settings.showsClock, onStep = slideshows::saveStep)
    }
}

@Composable
private fun GridActions(album: Long?, onPlay: () -> Unit, onUseForFamily: (Long) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Button(onClick = onPlay) { Text(stringResource(R.string.tv_play_slideshow)) }
        if (album != null) {
            OutlinedButton(onClick = { onUseForFamily(album) }) { Text(stringResource(R.string.tv_use_for_family)) }
        }
    }
}

/** The photos of [target]: one view model per target, kept while its screens are open. */
@Composable
private fun collection(target: TvTarget): TvCollectionViewModel {
    val collections: TvCollectionViewModel = hiltViewModel(key = "collection-$target")
    LaunchedEffect(target) { collections.show(target) }
    return collections
}

private const val MILLIS = 1_000L
