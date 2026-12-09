/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.cleanup

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.domain.cleanup.Cleanup
import com.nextcloud.photos.core.domain.cleanup.Duplicates
import com.nextcloud.photos.core.model.FolderPreview
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.feature.discover.R
import com.nextcloud.photos.feature.discover.folders.FolderImages

/**
 * Duplicates (SPEC §7.15, as iOS `DuplicatesScreen`): each set of identical copies as cards, the copy suggested to keep
 * marked with the reason; a tap keeps another copy; "Delete N copies…" asks first and moves them to the trash bin.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicatesScreen(
    state: CleanUpUiState,
    previews: FolderImages,
    actions: CleanUpActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val messages = remember { SnackbarHostState() }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.cleanup_duplicates)) },
                navigationIcon = { BackButton(onBack) },
            )
        },
        snackbarHost = { SnackbarHost(messages) },
    ) { padding ->
        val sets = state.duplicates
        when {
            sets == null -> Unit

            sets.isEmpty() -> StateMessage(
                icon = Icons.Outlined.CheckCircle,
                title = stringResource(R.string.cleanup_duplicates_empty_title),
                message = stringResource(R.string.cleanup_duplicates_empty_message),
                modifier = Modifier.padding(padding),
            )

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                item(key = "intro") {
                    Text(
                        stringResource(R.string.cleanup_duplicates_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(sets, key = { it.set.id }) { review -> DuplicateSetView(review, previews, actions) }
            }
        }
    }
    DeleteConfirmation(state, actions, messages)
}

@Composable
private fun DuplicateSetView(review: DuplicateReview, previews: FolderImages, actions: CleanUpActions) {
    val context = LocalContext.current
    val deletable = review.deletable
    val freed = Formatter.formatShortFileSize(context, review.freeableBytes)
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            pluralStringResource(R.plurals.cleanup_set_title, review.copies.size, review.copies.size, freed),
            style = MaterialTheme.typography.titleMedium,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(review.copies, key = { it.fileId }) { item ->
                CopyCard(item, kept = item.fileId == review.keptId, previews) {
                    actions.onKeep(review.set.id, item.fileId)
                }
            }
        }
        val reason = if (review.userChose) {
            stringResource(R.string.cleanup_keep_chosen)
        } else {
            stringResource(review.set.suggested.reason.text)
        }
        Text(
            "$reason ${stringResource(R.string.cleanup_keep_hint)}",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        if (deletable.isEmpty()) {
            Text(
                stringResource(R.string.cleanup_no_permission),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        } else {
            OutlinedButton(
                onClick = { actions.onDeleteCopies(review.set.id) },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error),
            ) {
                Text(pluralStringResource(R.plurals.cleanup_delete_copies, deletable.size, deletable.size))
            }
        }
    }
}

@Composable
internal fun CopyCard(item: MediaItem, kept: Boolean, previews: FolderImages, onKeep: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(CORNER)
    val badge = stringResource(if (kept) R.string.cleanup_keep else R.string.cleanup_delete)
    val folder = item.path.substringBeforeLast('/', "").ifEmpty { "/" }
    val size = Formatter.formatShortFileSize(context, item.size)
    Column(
        Modifier
            .width(CARD)
            .toggleable(value = kept, role = Role.RadioButton, onValueChange = { if (!kept) onKeep() })
            .clearAndSetSemantics {
                contentDescription = "$badge, ${item.name}, $folder, $size"
                role = Role.RadioButton
                selected = kept
            },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .size(CARD)
                .clip(shape)
                .background(colors.surfaceContainerHigh)
                .then(if (kept) Modifier.border(RING, colors.primary, shape) else Modifier),
        ) {
            previews.Preview(
                FolderPreview(item.fileId, item.etag),
                Modifier.fillMaxSize().then(if (kept) Modifier else Modifier.alpha(DIMMED)),
            )
            Surface(
                shape = CircleShape,
                color = if (kept) colors.primary else SCRIM,
                contentColor = if (kept) colors.onPrimary else Color.White,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Icon(
                        if (kept) Icons.Filled.CheckCircle else Icons.Outlined.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(BADGE_ICON),
                    )
                    Text(badge, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Text(item.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            folder,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
        )
        Text(size, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

/**
 * Large videos, or screenshots and screen recordings (SPEC §7.15, as iOS `FreeSpaceScreen`): a grid per category,
 * largest first, with each file's size; a tap selects, and "Delete" asks first with the count and size.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CandidatesScreen(
    section: CleanUpSection,
    state: CleanUpUiState,
    previews: FolderImages,
    actions: CleanUpActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val messages = remember { SnackbarHostState() }
    val selected = state.selectedItems(section)
    val all = state.items(section)
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (selected.isEmpty()) {
                            stringResource(section.title)
                        } else {
                            pluralStringResource(R.plurals.cleanup_selected, selected.size, selected.size)
                        },
                    )
                },
                navigationIcon = {
                    if (selected.isEmpty()) {
                        BackButton(onBack)
                    } else {
                        IconButton(onClick = actions.onClearSelection) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.cleanup_clear_selection))
                        }
                    }
                },
                actions = {
                    if (all.isNotEmpty()) {
                        TextButton(onClick = { actions.onToggleAll(section) }) {
                            val label = if (selected.size == all.size) {
                                R.string.cleanup_select_none
                            } else {
                                R.string.cleanup_select_all
                            }
                            Text(stringResource(label))
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (selected.isNotEmpty()) {
                BottomAppBar {
                    Text(
                        Formatter.formatShortFileSize(context, selected.sumOf { it.size }),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                    )
                    Button(
                        onClick = { actions.onDeleteSelection(section) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        modifier = Modifier.padding(end = 16.dp),
                    ) {
                        Text(pluralStringResource(R.plurals.cleanup_delete_n, selected.size, selected.size))
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(messages) },
    ) { padding ->
        val categories = state.categories(section)
        when {
            state.candidates == null -> Unit

            categories.isEmpty() -> StateMessage(
                icon = Icons.Outlined.CheckCircle,
                title = stringResource(R.string.cleanup_nothing_here),
                message = stringResource(section.emptyMessage),
                modifier = Modifier.padding(padding),
            )

            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(TILE_MIN),
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                categories.forEach { category ->
                    item(key = category.category.name, span = { GridItemSpan(maxLineSpan) }) {
                        CategoryHeader(category)
                    }
                    items(category.items, key = { it.fileId }) { item ->
                        CandidateTile(item, item.fileId in state.selection, previews) { actions.onToggle(item.fileId) }
                    }
                }
            }
        }
    }
    DeleteConfirmation(state, actions, messages)
}

@Composable
private fun CategoryHeader(category: Cleanup.Candidates) {
    val context = LocalContext.current
    val count = category.items.size
    Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
        Text(stringResource(category.category.title), style = MaterialTheme.typography.titleMedium)
        Text(
            pluralStringResource(
                R.plurals.cleanup_category_summary,
                count,
                count,
                Formatter.formatShortFileSize(context, category.totalBytes),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CandidateTile(item: MediaItem, selected: Boolean, previews: FolderImages, onToggle: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val size = Formatter.formatShortFileSize(context, item.size)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .background(colors.surfaceContainerHigh)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .clearAndSetSemantics {
                contentDescription = "${item.name}, $size"
                role = Role.Checkbox
                this.selected = selected
            },
    ) {
        previews.Preview(
            FolderPreview(item.fileId, item.etag),
            Modifier.fillMaxSize().then(
                if (selected) Modifier.padding(SELECTED_INSET).clip(RoundedCornerShape(CORNER)) else Modifier,
            ),
        )
        Icon(
            if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (selected) colors.primary else Color.White,
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(CHECK)
                .then(if (selected) Modifier.background(colors.surface, CircleShape) else Modifier),
        )
        Text(
            size,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                .background(SCRIM, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
        )
    }
}

private val Duplicates.KeepReason.text: Int
    get() = when (this) {
        Duplicates.KeepReason.FAVORITE -> R.string.cleanup_keep_favorite
        Duplicates.KeepReason.OWN_FILE -> R.string.cleanup_keep_own
        Duplicates.KeepReason.OLDEST -> R.string.cleanup_keep_oldest
        Duplicates.KeepReason.FIRST_BY_PATH -> R.string.cleanup_keep_first
    }

private val Cleanup.Category.title: Int
    get() = when (this) {
        Cleanup.Category.SCREENSHOTS -> R.string.cleanup_category_screenshots
        Cleanup.Category.SCREEN_RECORDINGS -> R.string.cleanup_category_recordings
        Cleanup.Category.LARGE_VIDEOS -> R.string.cleanup_large_videos
    }

private val CleanUpSection.emptyMessage: Int
    get() = when (this) {
        CleanUpSection.LARGE_VIDEOS -> R.string.cleanup_large_videos_empty
        else -> R.string.cleanup_screenshots_empty
    }

private val CORNER = 12.dp
private val CARD = 160.dp
private val RING = 3.dp
private val BADGE_ICON = 16.dp
private val TILE_MIN = 110.dp
private val CHECK = 24.dp
private val SELECTED_INSET = 8.dp
private val SCRIM = Color.Black.copy(alpha = 0.55f)
private const val DIMMED = 0.75f
