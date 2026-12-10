/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import android.view.KeyEvent
import com.nextcloud.photos.core.ui.KeyBinding
import com.nextcloud.photos.core.ui.KeyMap
import com.nextcloud.photos.feature.library.grid.GridMove

/** What a key does in the Library (SPEC §6.6). */
enum class LibraryKey {
    LEFT,
    RIGHT,
    UP,
    DOWN,
    FIRST,
    LAST,

    /** Enter: opens the photo under the cursor; in selection mode selects or deselects it. */
    OPEN,

    /** Space: the quick preview, the viewer, which Space closes again. */
    PREVIEW,

    /** Escape: ends the selection, else hides the cursor. */
    ESCAPE,
    SELECT_ALL,
    DELETE,
    FAVORITE,

    /** C: the 2–4 selected photos side by side (SPEC §7.8). */
    COMPARE,
    ZOOM_IN,
    ZOOM_OUT,
    UNDO,
    ;

    /** The cursor move of an arrow key; left and right swap in right-to-left layouts. */
    fun move(rtl: Boolean): GridMove? = when (this) {
        LEFT -> if (rtl) GridMove.FORWARD else GridMove.BACK
        RIGHT -> if (rtl) GridMove.BACK else GridMove.FORWARD
        UP -> GridMove.UP
        DOWN -> GridMove.DOWN
        FIRST -> GridMove.FIRST
        LAST -> GridMove.LAST
        else -> null
    }

    companion object {
        /** The Library's keys, as in Photos on the Mac and iPad (iOS §6.4, §15.5): ⌘ there is Ctrl here. */
        val MAP = KeyMap(
            listOf(
                KeyBinding(LEFT, KeyEvent.KEYCODE_DPAD_LEFT, shift = null, listed = false),
                KeyBinding(RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT, shift = null, listed = false),
                KeyBinding(UP, KeyEvent.KEYCODE_DPAD_UP, shift = null, listed = false),
                KeyBinding(DOWN, KeyEvent.KEYCODE_DPAD_DOWN, shift = null, listed = false),
                KeyBinding(FIRST, KeyEvent.KEYCODE_MOVE_HOME, shift = null, listed = false),
                KeyBinding(LAST, KeyEvent.KEYCODE_MOVE_END, shift = null, listed = false),
                KeyBinding(OPEN, KeyEvent.KEYCODE_ENTER),
                KeyBinding(OPEN, KeyEvent.KEYCODE_NUMPAD_ENTER, listed = false),
                KeyBinding(PREVIEW, KeyEvent.KEYCODE_SPACE),
                KeyBinding(ESCAPE, KeyEvent.KEYCODE_ESCAPE),
                KeyBinding(SELECT_ALL, KeyEvent.KEYCODE_A, ctrl = true),
                KeyBinding(FAVORITE, KeyEvent.KEYCODE_F),
                KeyBinding(COMPARE, KeyEvent.KEYCODE_C),
                KeyBinding(DELETE, KeyEvent.KEYCODE_FORWARD_DEL),
                KeyBinding(DELETE, KeyEvent.KEYCODE_DEL, listed = false),
                KeyBinding(UNDO, KeyEvent.KEYCODE_Z, ctrl = true),
                // Ctrl and "+" is Ctrl, Shift and "=" on most layouts; Ctrl and "=" zooms in too, as in browsers.
                KeyBinding(ZOOM_IN, KeyEvent.KEYCODE_EQUALS, ctrl = true, shift = null),
                KeyBinding(ZOOM_IN, KeyEvent.KEYCODE_PLUS, ctrl = true, shift = null, listed = false),
                KeyBinding(ZOOM_IN, KeyEvent.KEYCODE_NUMPAD_ADD, ctrl = true, listed = false),
                KeyBinding(ZOOM_OUT, KeyEvent.KEYCODE_MINUS, ctrl = true),
                KeyBinding(ZOOM_OUT, KeyEvent.KEYCODE_NUMPAD_SUBTRACT, ctrl = true, listed = false),
            ),
        )
    }
}

/** The key's label in the system's shortcut list, or null for keys not listed. */
internal fun LibraryKey.label(): Int? = when (this) {
    LibraryKey.OPEN -> R.string.library_key_open
    LibraryKey.PREVIEW -> R.string.library_key_preview
    LibraryKey.ESCAPE -> R.string.library_selection_cancel
    LibraryKey.SELECT_ALL -> R.string.library_key_select_all
    LibraryKey.FAVORITE -> R.string.library_key_favorite
    LibraryKey.COMPARE -> R.string.library_compare
    LibraryKey.DELETE -> R.string.library_delete
    LibraryKey.UNDO -> R.string.library_undo
    LibraryKey.ZOOM_IN -> R.string.library_key_zoom_in
    LibraryKey.ZOOM_OUT -> R.string.library_key_zoom_out
    else -> null
}
