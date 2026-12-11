/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.prompts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Camera
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.feature.discover.R
import com.nextcloud.photos.feature.discover.places.PlaceCovers
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val THUMBNAILS = 5

/** Photos in the album already are faded. */
private const val ADDED_ALPHA = 0.45f

/**
 * This week's theme at the top of Memories, with the photos added to it so far (as iOS `WeeklyPromptCard`); while
 * prompts are off, a small invitation that can be dismissed.
 */
@Composable
fun WeeklyPromptCard(
    state: WeeklyPromptUiState,
    thumbnails: PlaceCovers,
    actions: WeeklyPromptActions,
    modifier: Modifier = Modifier,
) {
    val week = state.current
    when {
        state.config.enabled && week != null -> PromptCard(week, thumbnails, actions, modifier)
        !state.config.enabled && !state.config.invitationDismissed -> Invitation(actions, modifier)
    }
    state.picker?.let { PromptPickerSheet(it, thumbnails, actions) }
    state.history?.let { PromptHistorySheet(it, actions) }
}

@Composable
private fun PromptCard(week: PromptWeekUi, thumbnails: PlaceCovers, actions: WeeklyPromptActions, modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.16f), accent.copy(alpha = 0.04f))))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Camera, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                stringResource(R.string.prompt_this_week),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp).weight(1f),
            )
            Text(
                weekRange(week),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            week.title,
            style = MaterialTheme.typography.displaySmall,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
        )
        Text(week.hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (week.photos.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.photos.take(THUMBNAILS).forEach { photo ->
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(6.dp))) {
                        thumbnails.Cover(photo.fileId, photo.etag, photo.blurHash, Modifier.matchParentSize())
                    }
                }
                repeat(THUMBNAILS - week.photos.size.coerceAtMost(THUMBNAILS)) { Spacer(Modifier.weight(1f)) }
            }
            Text(
                pluralStringResource(R.plurals.prompt_added, week.photos.size, week.photos.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { actions.onAddPhotos(week) }) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.prompt_add_photos), modifier = Modifier.padding(start = 8.dp))
            }
            val open = actions.onOpenAlbum
            val album = week.albumId
            if (open != null && album != null) {
                OutlinedButton(onClick = { open(album) }) { Text(stringResource(R.string.prompt_open_album)) }
            }
        }
        TextButton(onClick = actions.onOpenHistory) {
            Text(stringResource(R.string.prompt_past))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
private fun Invitation(actions: WeeklyPromptActions, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp),
    ) {
        Icon(Icons.Outlined.Camera, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.prompt_feature), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.prompt_invitation),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = actions.onTurnOn) { Text(stringResource(R.string.prompt_turn_on)) }
        }
        IconButton(onClick = actions.onDismissInvitation) {
            Icon(Icons.Default.Close, stringResource(R.string.prompt_not_now))
        }
    }
}

/** The photos taken this week; the chosen ones go into the prompt's album (as iOS `PromptPhotoPicker`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PromptPickerSheet(picker: PromptPicker, thumbnails: PlaceCovers, actions: WeeklyPromptActions) {
    ModalBottomSheet(onDismissRequest = actions.onClosePicker) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(picker.week.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (picker.saving) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                } else {
                    Button(onClick = actions.onAdd, enabled = picker.chosen.isNotEmpty()) {
                        Text(stringResource(R.string.prompt_add))
                    }
                }
            }
            Text(picker.week.hint, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (picker.failed) {
                Text(stringResource(R.string.prompt_add_failed), color = MaterialTheme.colorScheme.error)
            }
            val photos = picker.photos
            when {
                photos == null -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))

                photos.isEmpty() -> Column(Modifier.padding(vertical = 24.dp)) {
                    Text(stringResource(R.string.prompt_no_photos), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.prompt_no_photos_message),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(TILE_MIN),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.padding(bottom = 16.dp),
                ) {
                    items(photos, key = { it.fileId }) { photo -> PickerTile(photo, picker, thumbnails, actions) }
                }
            }
        }
    }
}

private val TILE_MIN = 90.dp

@Composable
private fun PickerTile(
    photo: TimelineEntry,
    picker: PromptPicker,
    thumbnails: PlaceCovers,
    actions: WeeklyPromptActions,
) {
    val added = photo.fileId in picker.inAlbum
    val selected = photo.fileId in picker.chosen
    Box(
        Modifier.aspectRatio(1f)
            .toggleable(value = selected || added, enabled = !added, role = Role.Checkbox) {
                actions.onToggle(photo.fileId)
            },
    ) {
        thumbnails.Cover(
            photo.fileId,
            photo.etag,
            photo.blurHash,
            Modifier.matchParentSize().alpha(if (added) ADDED_ALPHA else 1f),
        )
        if (added || selected) {
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = null,
                tint = if (added) Color.Gray else MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color.White, CircleShape),
            )
        }
    }
}

/** The weeks since prompts were turned on, each with how many photos were added or "Skipped". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PromptHistorySheet(weeks: List<PromptWeekUi>, actions: WeeklyPromptActions) {
    ModalBottomSheet(onDismissRequest = actions.onCloseHistory) {
        Text(
            stringResource(R.string.prompt_past),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        if (weeks.isEmpty()) {
            Text(
                stringResource(R.string.prompt_past_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        weeks.forEach { week ->
            val open = actions.onOpenAlbum
            val album = week.albumId
            ListItem(
                headlineContent = { Text(week.title) },
                supportingContent = { Text(weekRange(week)) },
                trailingContent = {
                    Text(
                        if (week.photos.isEmpty()) {
                            stringResource(R.string.prompt_skipped)
                        } else {
                            pluralStringResource(R.plurals.prompt_added, week.photos.size, week.photos.size)
                        },
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
                modifier = if (open != null && album != null) {
                    Modifier.clickable {
                        actions.onCloseHistory()
                        open(album)
                    }
                } else {
                    Modifier.semantics { contentDescription = week.title }
                },
            )
        }
        Spacer(Modifier.width(1.dp).padding(bottom = 24.dp))
    }
}

@Composable
private fun weekRange(week: PromptWeekUi): String {
    val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    return "${week.prompt.start.format(format)} – ${week.prompt.end.format(format)}"
}
