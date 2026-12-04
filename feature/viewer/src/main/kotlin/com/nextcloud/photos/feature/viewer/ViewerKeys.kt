/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import com.nextcloud.photos.core.ui.KeyBinding
import com.nextcloud.photos.core.ui.KeyMap
import com.nextcloud.photos.core.ui.KeyShortcuts

/** What a key does in the viewer (SPEC §6.6). */
enum class ViewerKey {
    LEFT,
    RIGHT,

    /** Escape, and Space as the end of the quick look that Space started in the grid. */
    CLOSE,
    FAVORITE,
    DELETE,
    INFO,
    UNDO,
    ;

    companion object {
        val MAP = KeyMap(
            listOf(
                KeyBinding(LEFT, KeyEvent.KEYCODE_DPAD_LEFT),
                KeyBinding(RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT),
                KeyBinding(CLOSE, KeyEvent.KEYCODE_ESCAPE),
                KeyBinding(CLOSE, KeyEvent.KEYCODE_SPACE, listed = false),
                KeyBinding(FAVORITE, KeyEvent.KEYCODE_F),
                KeyBinding(DELETE, KeyEvent.KEYCODE_FORWARD_DEL),
                KeyBinding(DELETE, KeyEvent.KEYCODE_DEL, listed = false),
                KeyBinding(INFO, KeyEvent.KEYCODE_I),
                KeyBinding(UNDO, KeyEvent.KEYCODE_Z, ctrl = true),
            ),
        )
    }
}

private fun ViewerKey.label(): Int = when (this) {
    ViewerKey.LEFT -> R.string.viewer_key_previous
    ViewerKey.RIGHT -> R.string.viewer_key_next
    ViewerKey.CLOSE -> R.string.viewer_close
    ViewerKey.FAVORITE -> R.string.viewer_key_favorite
    ViewerKey.DELETE -> R.string.viewer_delete
    ViewerKey.INFO -> R.string.viewer_info
    ViewerKey.UNDO -> R.string.viewer_undo
}

/** What the viewer's keys act on; each returns whether it did something. */
class ViewerKeyActions(
    val onPrevious: () -> Boolean,
    val onNext: () -> Boolean,
    val onClose: () -> Unit,
    val onFavorite: () -> Boolean,
    val onDelete: () -> Boolean,
    val onInfo: () -> Boolean,
    val onUndo: () -> Boolean,
)

/**
 * The viewer's keys (SPEC §6.6): left and right page (swapped in right-to-left layouts), Escape closes, F favourites,
 * Delete deletes, I shows the info, Ctrl+Z undoes the delete.
 */
@Composable
fun ViewerKeys(actions: ViewerKeyActions) {
    val resources = LocalResources.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val title = stringResource(R.string.viewer_keys_title)
    val group = remember(title, resources) { ViewerKey.MAP.group(title) { resources.getString(it.label()) } }
    KeyShortcuts(group) { press ->
        when (ViewerKey.MAP.command(press)) {
            ViewerKey.LEFT -> if (rtl) actions.onNext() else actions.onPrevious()
            ViewerKey.RIGHT -> if (rtl) actions.onPrevious() else actions.onNext()
            ViewerKey.CLOSE -> true.also { actions.onClose() }
            ViewerKey.FAVORITE -> actions.onFavorite()
            ViewerKey.DELETE -> actions.onDelete()
            ViewerKey.INFO -> actions.onInfo()
            ViewerKey.UNDO -> actions.onUndo()
            null -> false
        }
    }
}
