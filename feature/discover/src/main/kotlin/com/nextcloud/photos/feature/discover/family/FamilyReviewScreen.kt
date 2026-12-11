/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.family

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.data.family.FamilyAction
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.feature.discover.R
import com.nextcloud.photos.feature.discover.places.PlaceCovers
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val TILE = 88.dp

/** Under the empty circle of a deselected photo. */
private val CHECK_SHADE = Color.Black.copy(alpha = 0.3f)

/** Deselected photos are faded. */
private const val DESELECTED_ALPHA = 0.4f

/** Review with its view model: all family library suggestions; Options opens the setup. */
@Composable
fun FamilyReviewRoute(
    thumbnails: PlaceCovers,
    onBack: () -> Unit,
    onOptions: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FamilySuggestionsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    FamilyReviewScreen(
        state = state,
        thumbnails = thumbnails,
        onBack = onBack,
        actions = FamilySuggestionActions(
            onApply = viewModel::apply,
            onDismiss = viewModel::dismiss,
            onToggle = viewModel::toggle,
            onRefresh = viewModel::refresh,
            onOptions = onOptions,
        ),
        modifier = modifier,
    )
}

/**
 * All suggestions (as iOS `FamilySuggestionsScreen`): each with its photos to select, Move, Copy and "Not these"; pull
 * to look again; "No suggestions" while there are none.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FamilyReviewScreen(
    state: FamilySuggestionsUiState,
    thumbnails: PlaceCovers,
    onBack: () -> Unit,
    actions: FamilySuggestionActions,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { actions.onRefresh() }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.family_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.family_back))
                    }
                },
                actions = {
                    IconButton(onClick = actions.onOptions) {
                        Icon(Icons.Outlined.Settings, stringResource(R.string.family_options))
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.loading && state.suggestions.isNotEmpty(),
            onRefresh = actions.onRefresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            when {
                state.suggestions.isEmpty() && state.loading ->
                    LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))

                state.suggestions.isEmpty() -> StateMessage(
                    icon = Icons.Outlined.FamilyRestroom,
                    title = stringResource(R.string.family_no_suggestions),
                    message = stringResource(R.string.family_no_suggestions_message),
                )

                else -> Suggestions(state, thumbnails, actions)
            }
        }
    }
}

@Composable
private fun Suggestions(state: FamilySuggestionsUiState, thumbnails: PlaceCovers, actions: FamilySuggestionActions) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(TILE),
        contentPadding = PaddingValues(8.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (state.failed > 0) {
            item(key = "failed", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    pluralStringResource(R.plurals.family_failed, state.failed, state.failed),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(8.dp),
                )
            }
        }
        state.suggestions.forEachIndexed { index, suggestion ->
            val id = "${suggestion.suggestion.id}-$index"
            item(key = "header-$id", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 4.dp)) {
                    Text(headline(suggestion.suggestion), style = MaterialTheme.typography.titleMedium)
                    Text(
                        detail(suggestion.suggestion),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(suggestion.items, key = { "$id-${it.fileId}" }) { item ->
                val selected = item.fileId !in state.deselected
                val label = photoLabel(item.captureTime, item.kind == MediaKind.VIDEO)
                Box(
                    Modifier.aspectRatio(1f)
                        .semantics { contentDescription = label }
                        .toggleable(selected, role = Role.Checkbox) { actions.onToggle(item.fileId) },
                ) {
                    thumbnails.Cover(
                        item.fileId,
                        item.etag,
                        item.blurHash,
                        Modifier.matchParentSize().alpha(if (selected) 1f else DESELECTED_ALPHA),
                    )
                    Icon(
                        if (selected) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                        contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(22.dp)
                            // A white disc under the mark keeps it visible on any picture.
                            .background(if (selected) Color.White else CHECK_SHADE, CircleShape),
                    )
                }
            }
            item(key = "actions-$id", span = { GridItemSpan(maxLineSpan) }) {
                val chosen = state.chosen(suggestion)
                val busy = state.progress != null
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Button(
                        onClick = { actions.onApply(FamilyAction.MOVE, chosen) },
                        enabled = chosen.isNotEmpty() && !busy,
                    ) { Text(actionTitle(chosen.size, copies = false)) }
                    OutlinedButton(
                        onClick = { actions.onApply(FamilyAction.COPY, chosen) },
                        enabled = chosen.isNotEmpty() && !busy,
                    ) { Text(actionTitle(chosen.size, copies = true)) }
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = { actions.onDismiss(chosen.map { it.fileId }) },
                        enabled = chosen.isNotEmpty(),
                    ) { Text(stringResource(R.string.family_not_these), color = MaterialTheme.colorScheme.error) }
                }
                state.progress?.let { (done, total) ->
                    Row(Modifier.padding(horizontal = 8.dp)) {
                        Text(stringResource(R.string.family_progress, done, total))
                    }
                }
            }
        }
    }
}

/** "Photo, 4 July 2026" for TalkBack. */
@Composable
private fun photoLabel(captureTime: Long, video: Boolean): String {
    val date = Instant.ofEpochSecond(captureTime).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
    return stringResource(if (video) R.string.family_video_label else R.string.family_photo_label, date)
}
