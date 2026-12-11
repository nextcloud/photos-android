/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.ui.memories.memoryTitle
import com.nextcloud.photos.feature.discover.memories.MemoryActions
import com.nextcloud.photos.feature.discover.memories.MemoryCovers
import com.nextcloud.photos.feature.discover.memories.MemoryEmpty
import com.nextcloud.photos.feature.discover.memories.MemoryHeader
import com.nextcloud.photos.feature.discover.memories.MemoryViewModel
import com.nextcloud.photos.feature.library.FolderSlots
import com.nextcloud.photos.feature.library.LibraryRoute
import com.nextcloud.photos.feature.library.grid.TileImageLoader

/**
 * A memory's photos (ME-4, as iOS `MemoryScreen`): its cover with the title and dates above the library's grid
 * (selection, viewer, share and the rest come with it), "Play slideshow" and the memory's menu in the top bar.
 */
@Composable
fun MemoryDetail(
    memoryId: String,
    images: TileImageLoader,
    covers: MemoryCovers,
    actions: MemoryDetailActions,
    onBack: () -> Unit,
    onLogIn: () -> Unit,
) {
    // The memory itself, for the title, the header and the menu (the same ViewModel as the menu's).
    val viewModel: MemoryViewModel = hiltViewModel()
    LaunchedEffect(memoryId) { viewModel.setMemory(memoryId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val shown = state.memory
    val slots = FolderSlots(
        title = shown?.let { memoryTitle(it) },
        actions = {
            if (shown != null) {
                MemoryActions(
                    memory = shown,
                    onPlay = actions.onPlay,
                    onShowOnTv = actions.onShowOnTv,
                    onExportVideo = actions.onExportVideo,
                    canSaveAsAlbum = actions.canSaveAsAlbum,
                    onShareLink = actions.onShareLink,
                    viewModel = viewModel,
                )
            }
        },
        header = { shown?.let { MemoryHeader(it, covers) } },
        empty = { MemoryEmpty() },
    )
    LibraryRoute(
        images = images,
        onOpenPhoto = { actions.onOpenPhoto(it, memoryId) },
        onBack = onBack,
        onLogIn = onLogIn,
        onAddToAlbum = actions.onAddToAlbum,
        onShareViaNextcloud = actions.onShareViaNextcloud,
        onShareLink = actions.onSelectionShareLink,
        memory = memoryId,
        folderSlots = slots,
    )
}
