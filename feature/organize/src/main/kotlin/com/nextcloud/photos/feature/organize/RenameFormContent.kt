/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.organize

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.domain.organize.RenamePattern

/** The rename tab (SPEC §7.16, as iOS `RenameFixForm`): pattern, token buttons, counter start, preview. */
internal fun LazyListScope.renameForm(state: MetadataEditUiState, onRename: (RenameForm) -> Unit) {
    val form = state.rename
    heading("names", R.string.organize_new_names)
    item(key = "pattern") {
        OutlinedTextField(
            value = form.pattern,
            onValueChange = { onRename(form.copy(pattern = it)) },
            label = { Text(stringResource(R.string.organize_pattern)) },
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag(PATTERN_TAG),
        )
    }
    item(key = "tokens") {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RenamePattern.TOKENS.forEach { token ->
                AssistChip(
                    onClick = { onRename(form.copy(pattern = withToken(form.pattern, token))) },
                    label = { Text(stringResource(tokenTitle(token))) },
                )
            }
        }
    }
    item(key = "start") {
        Stepper(R.string.organize_counter_start, form.start, RenamePattern.MAX_START, min = 0) {
            onRename(form.copy(start = it))
        }
    }
    footer("names-footer", R.string.organize_rename_footer)
    heading("preview", R.string.organize_preview)
    val names = state.newNames
    val shown = state.photos.take(PREVIEW_ROWS)
    items(shown, key = { "rename-${it.item.fileId}" }) { photo -> RenamePreviewRow(photo, names[photo.item.fileId]) }
    if (state.photos.size > PREVIEW_ROWS) item(key = "more") { MoreRow(state.photos.size - PREVIEW_ROWS) }
}

/** A photo's name now and the new one (the same in grey when it stays), or why it can't be renamed. */
@Composable
private fun RenamePreviewRow(photo: EditablePhoto, newName: String?) {
    val monospace = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
    ListItem(
        headlineContent = { Text(photo.item.name, maxLines = 1) },
        supportingContent = {
            when {
                !photo.renamable -> Text(
                    stringResource(R.string.organize_cannot_rename),
                    color = MaterialTheme.colorScheme.error,
                )

                newName != null -> Text(newName, style = monospace, maxLines = 1)

                else -> Text(
                    photo.item.name,
                    style = monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        },
    )
}

/** Adds [token] to the end of [pattern] with a space before it, as iOS's token buttons do. */
internal fun withToken(pattern: String, token: String): String =
    if (pattern.isEmpty() || pattern.endsWith(" ")) pattern + token else "$pattern $token"

private fun tokenTitle(token: String): Int = when (token) {
    "{date}" -> R.string.organize_token_date
    "{time}" -> R.string.organize_token_time
    "{place}" -> R.string.organize_token_place
    "{counter}" -> R.string.organize_token_counter
    "{name}" -> R.string.organize_token_name
    "{camera}" -> R.string.organize_token_camera
    "{country}" -> R.string.organize_token_country
    else -> R.string.organize_token_year
}

/** The pattern field, for tests. */
const val PATTERN_TAG = "rename-pattern"

private const val PREVIEW_ROWS = 40
