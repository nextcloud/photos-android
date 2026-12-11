/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.nextcloud.photos.core.domain.editing.EditPreset
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.ui.presetName

/** A look being written into files: [done] of [total] files so far. */
data class LookProgress(val done: Int, val total: Int)

/**
 * Copy Edits on one edited photo, Paste Edits and Apply Preset ▸ on a selection with photos (SPEC §7.16, as iOS
 * `MediaGridScreen.editLookActions`); videos are not edited. Apply Preset opens its submenu ([PresetSubmenu]).
 */
internal fun editLookEntries(state: LibraryUiState, actions: SelectionActions, selectedPhotos: List<GridItem.Photo>) =
    buildList<Pair<Int, () -> Unit>> {
        val images = selectedPhotos.filter { it.entry.kind == MediaKind.IMAGE }
        if (images.isEmpty()) return@buildList
        val copy = actions.onCopyEdits
        val single = images.singleOrNull()?.takeIf { selectedPhotos.size == 1 }?.entry?.fileId
        if (copy != null && single != null && actions.canCopyEdits(single)) {
            add(R.string.library_copy_edits to { copy(single) })
        }
        val paste = actions.onPasteEdits
        if (paste != null && state.canPasteEdits) add(R.string.library_paste_edits to paste)
        if (actions.onApplyPreset != null && state.presets.isNotEmpty()) add(APPLY_PRESET to {})
    }

/** The overflow entry that opens the presets' submenu instead of running a command. */
internal val APPLY_PRESET = R.string.library_apply_preset

/** The "Apply Preset ▸" entry of a menu: its submenu opens in the menu's place. */
@Composable
internal fun ApplyPresetEntry(onOpen: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(APPLY_PRESET)) },
        trailingIcon = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        onClick = onOpen,
    )
}

/** The presets' submenu (as iOS's "Apply Preset ▸"): a back row, then every preset by name. */
@Composable
internal fun PresetSubmenu(presets: List<EditPreset>, onBack: () -> Unit, onPreset: (EditPreset) -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(APPLY_PRESET)) },
        leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.library_back)) },
        onClick = onBack,
    )
    HorizontalDivider()
    presets.forEach { preset ->
        DropdownMenuItem(text = { Text(presetName(preset)) }, onClick = { onPreset(preset) })
    }
}

/**
 * "Applying edits to 3 of 12…" while a look is written into files (as iOS's task progress), with Cancel; the files
 * written so far keep it.
 */
@Composable
internal fun LookProgressDialog(progress: LookProgress, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.library_applying_edits_title)) },
        text = {
            Column {
                val current = (progress.done + 1).coerceAtMost(progress.total)
                Text(stringResource(R.string.library_applying_edits, current, progress.total))
                Spacer(Modifier.height(16.dp))
                LinearProgressIndicator(
                    progress = { progress.done.toFloat() / progress.total.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.library_cancel)) } },
    )
}

/** The presets of "Apply Preset ▸" and what choosing one does. */
internal class PresetMenu(val presets: List<EditPreset>, val onApply: (EditPreset) -> Unit)
