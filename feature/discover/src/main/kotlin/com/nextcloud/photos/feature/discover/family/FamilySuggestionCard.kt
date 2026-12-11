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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.data.family.FamilyAction
import com.nextcloud.photos.core.domain.family.FamilySuggestion
import com.nextcloud.photos.feature.discover.R
import com.nextcloud.photos.feature.discover.places.PlaceCovers
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val THUMBNAILS = 4

/**
 * "These 14 photos show your family — move them to Family?" in Memories, with the newest suggestion (as iOS
 * `FamilySuggestionCard`): four pictures, a one-tap "Move 14" or "Copy 14" (the tap is the confirmation; nothing ever
 * happens on its own), "Review" and ✕ ("Don't suggest these photos again"). Nothing while there is no suggestion.
 */
@Composable
fun FamilySuggestionCard(
    state: FamilySuggestionsUiState,
    thumbnails: PlaceCovers,
    actions: FamilySuggestionActions,
    modifier: Modifier = Modifier,
) {
    val top = state.top ?: return
    val folder = state.settings.folder ?: return
    val copies = state.settings.copies
    Column(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Outlined.FamilyRestroom,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.family_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp).weight(1f),
            )
            IconButton(onClick = { actions.onDismiss(top.suggestion.fileIds) }) {
                Icon(Icons.Default.Close, stringResource(R.string.family_dismiss))
            }
        }
        Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth().clearAndSetSemantics {},
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                top.items.take(THUMBNAILS).forEach { item ->
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(6.dp))) {
                        thumbnails.Cover(item.fileId, item.etag, item.blurHash, Modifier.matchParentSize())
                    }
                }
                repeat(THUMBNAILS - top.items.size.coerceAtMost(THUMBNAILS)) { Spacer(Modifier.weight(1f)) }
            }
            Text(headline(top.suggestion), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(
                    if (copies) R.string.family_copy_question else R.string.family_move_question,
                    folder.name,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val progress = state.progress
                Button(
                    onClick = { actions.onApply(if (copies) FamilyAction.COPY else FamilyAction.MOVE, top.items) },
                    enabled = progress == null && top.items.isNotEmpty(),
                ) {
                    Text(
                        if (progress != null) {
                            stringResource(R.string.family_progress, progress.first, progress.second)
                        } else {
                            actionTitle(top.items.size, copies)
                        },
                    )
                }
                OutlinedButton(onClick = actions.onReview) { Text(stringResource(R.string.family_review)) }
            }
        }
    }
}

/** "These 14 photos show your family", "12 photos from Lisbon on 4 July", "12 photos from 4 July". */
@Composable
internal fun headline(suggestion: FamilySuggestion): String {
    val count = suggestion.fileIds.size
    return when (val reason = suggestion.reason) {
        is FamilySuggestion.Reason.People -> pluralStringResource(R.plurals.family_headline_people, count, count)

        is FamilySuggestion.Reason.SharedDay -> {
            val day = reason.day.format(DateTimeFormatter.ofPattern(dayPattern()))
            reason.place?.let { pluralStringResource(R.plurals.family_headline_day_place, count, count, it, day) }
                ?: pluralStringResource(R.plurals.family_headline_day, count, count, day)
        }
    }
}

/** "Anna and Ben · October 2026", or why a day is suggested. */
@Composable
internal fun detail(suggestion: FamilySuggestion): String = when (val reason = suggestion.reason) {
    is FamilySuggestion.Reason.People ->
        "${listText(reason.names)} · ${reason.month.format(DateTimeFormatter.ofPattern("LLLL yyyy"))}"

    is FamilySuggestion.Reason.SharedDay -> stringResource(R.string.family_detail_day)
}

/** "Move 14" or "Copy 14". */
@Composable
internal fun actionTitle(count: Int, copies: Boolean): String =
    pluralStringResource(if (copies) R.plurals.family_copy else R.plurals.family_move, count, count)

/** Day and month in the user's language ("4 July", "July 4"). */
private fun dayPattern(): String = android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMMM")
