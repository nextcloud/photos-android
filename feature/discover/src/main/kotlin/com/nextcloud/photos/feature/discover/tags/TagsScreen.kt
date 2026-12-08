/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.tags

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.FolderPreview
import com.nextcloud.photos.core.model.Tag
import com.nextcloud.photos.core.ui.FailureBanner
import com.nextcloud.photos.core.ui.OfflineBanner
import com.nextcloud.photos.feature.discover.R
import com.nextcloud.photos.feature.discover.folders.FolderImages

/** The Tags view (SPEC §7.10, TG-1) with its view model; a tag opens its photos ([onOpen]). */
@Composable
fun TagsRoute(
    images: FolderImages,
    onOpen: (Tag) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onLogIn: () -> Unit = {},
    selectedId: Long? = null,
    viewModel: TagsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    TagsScreen(state, images, onOpen, onBack, modifier, viewModel::refresh, onLogIn, selectedId)
}

/**
 * The tags on the user's photos as cards (TG-1, as the Photos web app's Tags view): a photo with the tag, its name
 * and how many photos have it. Tags come from Files, the web, other apps (Recognize's object tags) and this app.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagsScreen(
    state: TagsUiState,
    images: FolderImages,
    onOpen: (Tag) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onRefresh: () -> Unit = {},
    onLogIn: () -> Unit = {},
    selectedId: Long? = null,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tags_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.tags_back))
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing && state.loaded,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            TagsContent(state, images, onOpen, onRefresh, onLogIn, selectedId)
        }
    }
}

@Composable
private fun TagsContent(
    state: TagsUiState,
    images: FolderImages,
    onOpen: (Tag) -> Unit,
    onRefresh: () -> Unit,
    onLogIn: () -> Unit,
    selectedId: Long?,
) {
    val failure = state.failure
    when {
        !state.loaded -> Unit

        // Nothing known yet: skeleton cards while the first listing runs.
        state.tags.isEmpty() && state.refreshing -> TagSkeleton()

        state.tags.isEmpty() -> Column {
            if (!state.online) OfflineBanner()
            StateMessage(
                icon = Icons.AutoMirrored.Outlined.Label,
                title = stringResource(R.string.tags_empty_title),
                message = stringResource(R.string.tags_empty_message),
            )
        }

        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(CARD_MIN),
            contentPadding = PaddingValues(start = GRID_PADDING, end = GRID_PADDING, top = 4.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            val full: (androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope) -> GridItemSpan =
                { GridItemSpan(it.maxLineSpan) }
            when {
                !state.online -> item(span = full) { OfflineBanner() }

                failure != null -> item(span = full) {
                    FailureBanner(failure, onRetry = onRefresh, onLogIn = onLogIn)
                }
            }
            items(state.tags, key = { it.id }) { tag ->
                TagCard(tag, images, onOpen, selected = tag.id == selectedId)
            }
        }
    }
}

/** A tag as a card (TG-1): a photo with it, or a tag glyph; its colour where it has one; name and count. */
@Composable
fun TagCard(
    tag: Tag,
    images: FolderImages,
    onOpen: (Tag) -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    val count = pluralStringResource(R.plurals.tags_count, tag.count, tag.count)
    val description = stringResource(R.string.tags_tag_description, tag.name, count)
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(CORNER)
    Column(
        modifier
            .clip(shape)
            .clickable { onOpen(tag) }
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                this.selected = selected
            }
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(shape)
                .background(colors.surfaceContainerHigh)
                .then(if (selected) Modifier.border(RING, colors.primary, shape) else Modifier),
        ) {
            val cover = tag.cover
            if (cover == null) {
                Icon(
                    Icons.AutoMirrored.Outlined.Label,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center).size(GLYPH),
                )
            } else {
                images.Preview(FolderPreview(cover.fileId, cover.etag), Modifier.fillMaxSize())
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            tagColor(tag.color)?.let { color ->
                Box(Modifier.padding(end = 6.dp).size(DOT).clip(CircleShape).background(color))
            }
            Text(tag.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            count,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** A tag's `#rrggbb` colour; null when it has none or it can't be read. */
internal fun tagColor(value: String?): Color? {
    val hex = value?.removePrefix("#")?.takeIf { it.length == RGB_DIGITS } ?: return null
    val rgb = hex.toLongOrNull(HEX) ?: return null
    return Color(OPAQUE or rgb)
}

/** Grey cards while the tags load for the first time (SPEC §6.3: no spinners where content can be shown). */
@Composable
private fun TagSkeleton() {
    val colors = MaterialTheme.colorScheme
    LazyVerticalGrid(
        columns = GridCells.Adaptive(CARD_MIN),
        contentPadding = PaddingValues(start = GRID_PADDING, end = GRID_PADDING, top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        userScrollEnabled = false,
        modifier = Modifier.fillMaxSize().clearAndSetSemantics {},
    ) {
        items(SKELETON_CARDS) {
            Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(CORNER))
                        .background(colors.surfaceContainerHigh),
                )
                Box(Modifier.fillMaxWidth(HALF).height(LINE).clip(CircleShape).background(colors.surfaceContainerHigh))
            }
        }
    }
}

private val CORNER = 12.dp
private val RING = 3.dp
private val GLYPH = 48.dp
private val DOT = 10.dp
private val LINE = 12.dp
private val CARD_MIN = 150.dp
private val GRID_PADDING = 12.dp
private const val HALF = 0.5f
private const val SKELETON_CARDS = 6
private const val RGB_DIGITS = 6
private const val HEX = 16
private const val OPAQUE = 0xFF000000L
