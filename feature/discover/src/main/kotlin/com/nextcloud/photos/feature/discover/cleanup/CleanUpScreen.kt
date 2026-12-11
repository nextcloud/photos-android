/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.cleanup

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BurstMode
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Screenshot
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.backup.DeviceSpace
import com.nextcloud.photos.core.model.FolderPreview
import com.nextcloud.photos.feature.discover.R
import com.nextcloud.photos.feature.discover.folders.FolderImages

/**
 * Clean up (SPEC §7.15, as iOS §19.3) with its view model: the overview with [section] null, else the screen that
 * reviews that section ([onOpenSection] opens it on top).
 */
@Composable
fun CleanUpRoute(
    section: CleanUpSection?,
    previews: FolderImages,
    onOpenSection: (CleanUpSection) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenFreeUp: (canFreeUp: Boolean) -> Unit = {},
    viewModel: CleanUpViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val actions = CleanUpActions(
        onOpenSection = onOpenSection,
        onKeep = viewModel::keep,
        onDeleteCopies = viewModel::askDeleteCopies,
        onKeepShot = viewModel::keepShot,
        onDeleteShots = viewModel::askDeleteShots,
        onCompareNow = viewModel::compareNow,
        onTurnOnSimilar = viewModel::turnOnSimilar,
        onOpenFreeUp = onOpenFreeUp,
        onToggle = viewModel::toggle,
        onToggleAll = viewModel::toggleAll,
        onClearSelection = viewModel::clearSelection,
        onDeleteSelection = viewModel::askDeleteSelection,
        onConfirmDelete = { viewModel.confirmDelete() },
        onConfirmDeleteKeepingAlbums = { viewModel.confirmDelete(keepInAlbums = true) },
        onDismissConfirm = viewModel::dismissConfirm,
        onUndo = viewModel::undoDelete,
        onDeletedShown = viewModel::deletedShown,
    )
    when (section) {
        null -> CleanUpScreen(state, previews, actions, onBack, modifier)
        CleanUpSection.DUPLICATES -> DuplicatesScreen(state, previews, actions, onBack, modifier)
        CleanUpSection.SIMILAR_SHOTS -> SimilarShotsScreen(state, previews, actions, onBack, modifier)
        else -> CandidatesScreen(section, state, previews, actions, onBack, modifier)
    }
}

/**
 * The overview: "Up to X can be freed", then one row per section with what it found, its size and up to six
 * pictures; a row opens the screen that reviews and deletes. Nothing is deleted until the user confirms.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CleanUpScreen(
    state: CleanUpUiState,
    previews: FolderImages,
    actions: CleanUpActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.cleanup_title)) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            item(key = "headline") {
                val total = state.totalBytes
                Text(
                    text = when {
                        !state.loaded -> stringResource(R.string.cleanup_looking)
                        total == 0L -> stringResource(R.string.cleanup_nothing)
                        else -> stringResource(R.string.cleanup_total, Formatter.formatShortFileSize(context, total))
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            CleanUpSection.entries.forEach { section ->
                item(key = section.name) {
                    SectionRow(section, state, previews, onClick = { actions.onOpenSection(section) })
                }
            }
            state.deviceSpace?.let { space ->
                item(key = "device-header") {
                    Text(
                        stringResource(R.string.cleanup_on_this_phone),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                item(key = "device") { DeviceSpaceRow(space, onClick = { actions.onOpenFreeUp(space.canFreeUp) }) }
            }
            item(key = "footer") {
                Text(
                    stringResource(R.string.cleanup_footer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun SectionRow(section: CleanUpSection, state: CleanUpUiState, previews: FolderImages, onClick: () -> Unit) {
    val context = LocalContext.current
    val title = stringResource(section.title)
    val bytes = state.bytes(section)
    val size = Formatter.formatShortFileSize(context, bytes)
    val summary = summary(section, state, size)
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = "$title, $summary"
                role = Role.Button
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(section.icon, contentDescription = null, tint = colors.primary)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(summary, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            if (state.loaded && bytes > 0) {
                Text(size, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
            )
        }
        val pictures = state.previews(section)
        if (pictures.isNotEmpty()) {
            Row(Modifier.padding(start = ICON_INSET), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                pictures.forEach { item ->
                    Box(Modifier.size(THUMB).clip(RoundedCornerShape(6.dp)).background(colors.surfaceContainerHigh)) {
                        previews.Preview(FolderPreview(item.fileId, item.etag), Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

/**
 * "Free up space on this phone" (as iOS §19.3 row 5): the storage left on the device, and what free-up would make
 * room for when it can run here; opens free-up, else the backup screen.
 */
@Composable
private fun DeviceSpaceRow(space: DeviceSpace, onClick: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val title = stringResource(R.string.cleanup_free_up_device)
    val summary = stringResource(
        R.string.cleanup_device_available,
        Formatter.formatShortFileSize(context, space.availableBytes),
    )
    val freeable = space.estimate?.takeIf { it.count > 0 }?.let { Formatter.formatShortFileSize(context, it.bytes) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = listOfNotNull(title, summary, freeable).joinToString(", ")
                role = Role.Button
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(Icons.Outlined.PhoneAndroid, contentDescription = null, tint = colors.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(summary, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        freeable?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant) }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.onSurfaceVariant)
    }
}

/** What a section's row says it found. */
@Composable
private fun summary(section: CleanUpSection, state: CleanUpUiState, size: String): String = when {
    !state.loaded -> stringResource(R.string.cleanup_looking_short)

    section == CleanUpSection.DUPLICATES -> state.duplicates.orEmpty().size.let { sets ->
        if (sets == 0) {
            stringResource(R.string.cleanup_duplicates_none)
        } else {
            pluralStringResource(R.plurals.cleanup_duplicates_summary, sets, sets, size)
        }
    }

    // "Find similar photos" is off: the row says so (as iOS), its screen offers to turn it on.
    section == CleanUpSection.SIMILAR_SHOTS && state.similarStatus.off -> stringResource(R.string.cleanup_similar_off)

    section == CleanUpSection.SIMILAR_SHOTS -> state.similar.orEmpty().size.let { series ->
        if (series == 0) {
            stringResource(R.string.cleanup_similar_none)
        } else {
            pluralStringResource(R.plurals.cleanup_similar_summary, series, series, size)
        }
    }

    else -> state.items(section).size.let { count ->
        if (count == 0) {
            stringResource(section.none)
        } else {
            pluralStringResource(section.summary, count, count, size)
        }
    }
}

/** Asks before a delete: count, size, and the albums deleted copies leave; a snackbar with Undo after it. */
@Composable
internal fun DeleteConfirmation(state: CleanUpUiState, actions: CleanUpActions, messages: SnackbarHostState) {
    val context = LocalContext.current
    state.confirm?.let { request ->
        val count = request.items.size
        val size = Formatter.formatShortFileSize(context, request.bytes)
        AlertDialog(
            onDismissRequest = actions.onDismissConfirm,
            title = { Text(pluralStringResource(R.plurals.cleanup_delete_title, count, count)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.cleanup_delete_message, size))
                    if (request.albums.isNotEmpty()) {
                        Text(stringResource(R.string.cleanup_delete_albums, request.albums.joinToString(", ")))
                    }
                    if (request.keptShared) Text(stringResource(R.string.cleanup_delete_kept_shared))
                }
            },
            confirmButton = {
                // "Keep in albums" first: the photo stays in the albums (as iOS).
                if (request.keep != null) {
                    TextButton(onClick = actions.onConfirmDeleteKeepingAlbums) {
                        Text(stringResource(R.string.cleanup_delete_keep_albums))
                    }
                }
                TextButton(onClick = actions.onConfirmDelete) { Text(stringResource(R.string.cleanup_delete)) }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissConfirm) { Text(stringResource(R.string.cleanup_cancel)) }
            },
        )
    }
    val deleted = state.deleted
    val message = deleted?.let { pluralStringResource(R.plurals.cleanup_deleted, it.count, it.count) }
    val undo = stringResource(R.string.cleanup_undo)
    LaunchedEffect(deleted) {
        if (deleted != null && message != null) {
            val result = messages.showSnackbar(message, undo, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) actions.onUndo() else actions.onDeletedShown()
        }
    }
}

@Composable
internal fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cleanup_back))
    }
}

internal val CleanUpSection.title: Int
    get() = when (this) {
        CleanUpSection.DUPLICATES -> R.string.cleanup_duplicates
        CleanUpSection.SIMILAR_SHOTS -> R.string.cleanup_similar_shots
        CleanUpSection.LARGE_VIDEOS -> R.string.cleanup_large_videos
        CleanUpSection.SCREENSHOTS -> R.string.cleanup_screenshots
    }

private val CleanUpSection.summary: Int
    get() = when (this) {
        CleanUpSection.LARGE_VIDEOS -> R.plurals.cleanup_large_videos_summary
        else -> R.plurals.cleanup_screenshots_summary
    }

private val CleanUpSection.none: Int
    get() = when (this) {
        CleanUpSection.LARGE_VIDEOS -> R.string.cleanup_large_videos_none
        else -> R.string.cleanup_screenshots_none
    }

private val CleanUpSection.icon: ImageVector
    get() = when (this) {
        CleanUpSection.DUPLICATES -> Icons.Outlined.FileCopy
        CleanUpSection.SIMILAR_SHOTS -> Icons.Outlined.BurstMode
        CleanUpSection.LARGE_VIDEOS -> Icons.Outlined.VideoFile
        CleanUpSection.SCREENSHOTS -> Icons.Outlined.Screenshot
    }

/** The Collections row's icon. */
val CleanUpIcon: ImageVector get() = Icons.Outlined.CleaningServices

private val THUMB = 48.dp
private val ICON_INSET = 40.dp
