/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Keyboard shortcuts and Ctrl+scroll reach the screen on top (SPEC §6.6). */
@RunWith(AndroidJUnit4::class)
class HardwareKeysTest {
    private enum class Command { MOVE, ALL, ZOOM }

    private val map = KeyMap(
        listOf(
            KeyBinding(Command.MOVE, KeyEvent.KEYCODE_DPAD_LEFT, shift = null, listed = false),
            KeyBinding(Command.ALL, KeyEvent.KEYCODE_A, ctrl = true),
            KeyBinding(Command.ZOOM, KeyEvent.KEYCODE_EQUALS, ctrl = true, shift = null),
        ),
    )

    @Test
    fun bindingsMatchTheirModifiers() {
        assertEquals(Command.MOVE, map.command(KeyPress(KeyEvent.KEYCODE_DPAD_LEFT)))
        assertEquals(Command.MOVE, map.command(KeyPress(KeyEvent.KEYCODE_DPAD_LEFT, shift = true)))
        assertNull(map.command(KeyPress(KeyEvent.KEYCODE_DPAD_LEFT, ctrl = true)))
        assertEquals(Command.ALL, map.command(KeyPress(KeyEvent.KEYCODE_A, ctrl = true)))
        assertNull(map.command(KeyPress(KeyEvent.KEYCODE_A)))
        assertNull(map.command(KeyPress(KeyEvent.KEYCODE_A, ctrl = true, shift = true)))
        assertNull(map.command(KeyPress(KeyEvent.KEYCODE_A, ctrl = true, alt = true)))
        assertEquals(Command.ZOOM, map.command(KeyPress(KeyEvent.KEYCODE_EQUALS, ctrl = true, shift = true)))
    }

    @Test
    fun theShortcutListHasTheListedBindings() {
        val group = map.group("Library") { if (it == Command.ZOOM) null else it.name }
        assertEquals(listOf(KeyShortcut("ALL", KeyEvent.KEYCODE_A, ctrl = true)), group.shortcuts)
    }

    @Test
    fun theScreenOnTopGetsTheKeysFirst() {
        val keys = HardwareKeys()
        val seen = mutableListOf<String>()
        keys.add(
            KeyHandler({ ShortcutGroup("below", emptyList()) }, {
                seen += "below"
                true
            }),
        )
        val removeTop = keys.add(
            KeyHandler({ ShortcutGroup("top", emptyList()) }, {
                seen += "top"
                it.keyCode == 1
            }),
        )
        assertTrue(keys.onKey(KeyPress(1)))
        assertTrue(keys.onKey(KeyPress(2)))
        assertEquals(listOf("top", "top", "below"), seen)
        assertEquals(listOf("top", "below"), keys.groups().map { it.title })
        assertEquals(listOf("top", "below"), keys.keyboardShortcutGroups().map { it.label })
        removeTop()
        assertEquals(listOf("below"), keys.groups().map { it.title })
    }

    @Test
    fun theReleaseOfAHandledKeyIsSwallowed() {
        val keys = HardwareKeys()
        keys.add(KeyHandler({ null }, { it.keyCode == KeyEvent.KEYCODE_ENTER }))
        assertTrue(keys.dispatch(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
        assertTrue(keys.dispatch(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)))
        assertFalse(keys.dispatch(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)))
        assertFalse(keys.dispatch(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB)))
    }

    @Test
    fun metaShortcutsBelongToTheSystemAndLettersToTextFields() {
        val keys = HardwareKeys()
        val pressed = mutableListOf<KeyPress>()
        keys.add(
            KeyHandler({ null }, {
                pressed += it
                true
            }),
        )
        assertFalse(keys.dispatch(key(KeyEvent.KEYCODE_SLASH, KeyEvent.META_META_ON)))
        assertFalse(keys.dispatch(key(KeyEvent.KEYCODE_F), textFocused = true))
        assertTrue(keys.dispatch(key(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON), textFocused = true))
        assertEquals(listOf(KeyPress(KeyEvent.KEYCODE_A, ctrl = true)), pressed)
    }

    @Test
    fun ctrlAndTheScrollWheelZoomOneStepPerNotch() {
        val keys = HardwareKeys()
        val steps = mutableListOf<Int>()
        keys.add(
            KeyHandler({ null }, { false }, {
                steps += it
                true
            }),
        )
        assertTrue(keys.dispatchGenericMotion(scroll(1f, KeyEvent.META_CTRL_ON)))
        assertTrue(keys.dispatchGenericMotion(scroll(-1f, KeyEvent.META_CTRL_ON)))
        // A touchpad: small amounts add up to a notch.
        assertTrue(keys.dispatchGenericMotion(scroll(0.4f, KeyEvent.META_CTRL_ON)))
        assertTrue(keys.dispatchGenericMotion(scroll(0.7f, KeyEvent.META_CTRL_ON)))
        assertEquals(listOf(1, -1, 1), steps)
        // Without Ctrl the grid scrolls.
        assertFalse(keys.dispatchGenericMotion(scroll(1f, 0)))
    }

    private fun key(code: Int, meta: Int = 0) = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, meta)

    private fun scroll(amount: Float, meta: Int): MotionEvent {
        val properties = MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_MOUSE }
        val coords = MotionEvent.PointerCoords().apply { setAxisValue(MotionEvent.AXIS_VSCROLL, amount) }
        return MotionEvent.obtain(
            0, 0, MotionEvent.ACTION_SCROLL, 1, arrayOf(properties), arrayOf(coords), meta, 0, 1f, 1f, 0, 0,
            InputDevice.SOURCE_MOUSE, 0,
        )
    }
}
