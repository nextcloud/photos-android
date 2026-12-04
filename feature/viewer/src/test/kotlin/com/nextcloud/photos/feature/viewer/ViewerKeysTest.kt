/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import android.view.KeyEvent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.ui.HardwareKeys
import com.nextcloud.photos.core.ui.KeyPress
import com.nextcloud.photos.core.ui.LocalHardwareKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The viewer's hardware keys (SPEC §6.6). */
@RunWith(AndroidJUnit4::class)
class ViewerKeysTest {
    @get:Rule
    val compose = createComposeRule()

    private val keys = HardwareKeys()
    private val calls = mutableListOf<String>()
    private var deleted = false

    private val actions = ViewerKeyActions(
        onPrevious = {
            calls += "previous"
            true
        },
        onNext = {
            calls += "next"
            true
        },
        onClose = { calls += "close" },
        onFavorite = {
            calls += "favorite"
            true
        },
        onDelete = {
            calls += "delete"
            deleted = true
            true
        },
        onInfo = {
            calls += "info"
            true
        },
        onUndo = { deleted.also { if (it) calls += "undo" } },
    )

    private fun show(direction: LayoutDirection = LayoutDirection.Ltr) = compose.setContent {
        CompositionLocalProvider(LocalHardwareKeys provides keys, LocalLayoutDirection provides direction) {
            ViewerKeys(actions)
        }
    }

    private fun press(keyCode: Int, ctrl: Boolean = false): Boolean {
        var handled = false
        compose.runOnIdle { handled = keys.onKey(KeyPress(keyCode, ctrl = ctrl)) }
        return handled
    }

    @Test
    fun keysActOnThePhotoShown() {
        show()
        assertFalse(press(KeyEvent.KEYCODE_Z, ctrl = true)) // nothing to undo yet
        listOf(
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_F,
            KeyEvent.KEYCODE_I,
            KeyEvent.KEYCODE_FORWARD_DEL,
        ).forEach { assertTrue(press(it)) }
        assertTrue(press(KeyEvent.KEYCODE_Z, ctrl = true))
        assertTrue(press(KeyEvent.KEYCODE_ESCAPE))
        assertTrue(press(KeyEvent.KEYCODE_SPACE))
        assertFalse(press(KeyEvent.KEYCODE_A, ctrl = true))
        assertEquals(listOf("next", "previous", "favorite", "info", "delete", "undo", "close", "close"), calls)
    }

    @Test
    fun leftAndRightSwapInRightToLeftLayouts() {
        show(LayoutDirection.Rtl)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(listOf("next"), calls)
    }

    @Test
    fun theShortcutListNamesTheViewersKeys() {
        show()
        val group = keys.groups().single()
        assertEquals("Viewer", group.title)
        assertEquals(
            listOf(
                "Previous photo",
                "Next photo",
                "Close",
                "Add to or remove from favourites",
                "Delete",
                "Info",
                "Undo",
            ),
            group.shortcuts.map { it.label },
        )
    }
}
