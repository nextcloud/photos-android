/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.tv.browse.TvCollectionViewModel
import com.nextcloud.photos.tv.browse.TvGridScreen
import com.nextcloud.photos.tv.browse.TvVideoPlayer
import com.nextcloud.photos.tv.browse.TvViewer
import com.nextcloud.photos.tv.home.TvHomeActions
import com.nextcloud.photos.tv.home.TvHomeScreen
import com.nextcloud.photos.tv.home.TvHomeViewModel
import com.nextcloud.photos.tv.home.TvTarget
import kotlinx.coroutines.launch

/** Home and the screens opened from it; Back goes one screen back (SPEC §9). */
@Composable
fun TvNavigation(account: Account) {
    val stack = remember(account.id) { mutableStateListOf<TvRoute>() }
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
                ),
            )
        }

        is TvRoute.Grid -> saved.SaveableStateProvider("grid-${top.target}") {
            val collections = collection(top.target)
            val state by collections.state.collectAsStateWithLifecycle()
            TvGridScreen(state, onOpen = { stack += TvRoute.Viewer(top.target, it) })
        }

        is TvRoute.Viewer -> {
            val collections = collection(top.target)
            val state by collections.state.collectAsStateWithLifecycle()
            state?.let { collection ->
                TvViewer(collection.photos, top.fileId, collections::details) { video ->
                    scope.launch { collections.video(video)?.let { stack += TvRoute.Video(it) } }
                }
            }
        }

        is TvRoute.Video -> TvVideoPlayer(top.video.url, top.video.client)
    }
}

/** The photos of [target]: one view model per target, kept while its screens are open. */
@Composable
private fun collection(target: TvTarget): TvCollectionViewModel {
    val collections: TvCollectionViewModel = hiltViewModel(key = "collection-$target")
    LaunchedEffect(target) { collections.show(target) }
    return collections
}
