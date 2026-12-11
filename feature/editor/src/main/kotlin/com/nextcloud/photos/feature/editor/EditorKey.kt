/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.nextcloud.photos.core.ui.KeyBinding
import com.nextcloud.photos.core.ui.KeyMap
import com.nextcloud.photos.core.ui.KeyShortcuts

/** What a key does in the editor (SPEC §6.6). */
enum class EditorKey {
    UNDO,
    REDO,
    ;

    companion object {
        /** Ctrl+Z undoes, Ctrl+Shift+Z and Ctrl+Y redo (as the system's text fields and iOS's Edit menu). */
        val MAP = KeyMap(
            listOf(
                KeyBinding(UNDO, KeyEvent.KEYCODE_Z, ctrl = true),
                KeyBinding(REDO, KeyEvent.KEYCODE_Z, ctrl = true, shift = true),
                KeyBinding(REDO, KeyEvent.KEYCODE_Y, ctrl = true, listed = false),
            ),
        )
    }
}

/**
 * The editor's keys: Undo and Redo of the edit. They are used also when there is nothing to undo, so the viewer under
 * the editor does not undo its own last change.
 */
@Composable
internal fun EditorKeys(state: EditorUiState, actions: EditorActions) {
    val resources = LocalResources.current
    val title = stringResource(R.string.editor_keys_title)
    val group = remember(title, resources) {
        EditorKey.MAP.group(title) { key ->
            resources.getString(
                when (key) {
                    EditorKey.UNDO -> R.string.editor_undo
                    EditorKey.REDO -> R.string.editor_redo
                },
            )
        }
    }
    KeyShortcuts(group) { press ->
        val idle = state.working == null
        when (EditorKey.MAP.command(press)) {
            EditorKey.UNDO -> true.also { if (idle && state.canUndo) actions.onUndo() }
            EditorKey.REDO -> true.also { if (idle && state.canRedo) actions.onRedo() }
            null -> false
        }
    }
}
