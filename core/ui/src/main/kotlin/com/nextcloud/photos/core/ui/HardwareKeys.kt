/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import android.view.InputDevice
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.math.abs
import kotlin.math.sign

/** A key pressed on a hardware keyboard, with the modifiers that matter for the app's shortcuts. */
data class KeyPress(val keyCode: Int, val ctrl: Boolean = false, val shift: Boolean = false, val alt: Boolean = false)

/**
 * A key a command is bound to.
 *
 * @param shift true or false to require Shift pressed or not; null for either (arrows: Shift extends the selection)
 * @param listed whether it shows in the system's keyboard shortcut list (Meta+/); alternative keys of the same command
 *   are not listed twice
 */
data class KeyBinding<T>(
    val command: T,
    val keyCode: Int,
    val ctrl: Boolean = false,
    val shift: Boolean? = false,
    val listed: Boolean = true,
) {
    fun matches(press: KeyPress) =
        press.keyCode == keyCode && press.ctrl == ctrl && !press.alt && (shift == null || press.shift == shift)
}

/** A shortcut as the system's keyboard shortcut list shows it. */
data class KeyShortcut(val label: String, val keyCode: Int, val ctrl: Boolean = false, val shift: Boolean = false)

/** The shortcuts of one screen under a title (SPEC §6.6). */
data class ShortcutGroup(val title: String, val shortcuts: List<KeyShortcut>)

/** The commands of a screen and their keys: one table for handling keys and for the shortcut list. */
class KeyMap<T>(val bindings: List<KeyBinding<T>>) {
    fun command(press: KeyPress): T? = bindings.firstOrNull { it.matches(press) }?.command

    /** The listed bindings, labelled; commands without a label are left out. */
    fun group(title: String, label: (T) -> String?): ShortcutGroup = ShortcutGroup(
        title,
        bindings.filter { it.listed }.mapNotNull { binding ->
            label(binding.command)?.let { KeyShortcut(it, binding.keyCode, binding.ctrl, binding.shift == true) }
        },
    )
}

/** What the screen on top does with keys and with Ctrl and the scroll wheel. */
class KeyHandler(
    val group: () -> ShortcutGroup?,
    val onKey: (KeyPress) -> Boolean,
    /** Zoom steps from Ctrl and the scroll wheel: positive zooms in (larger photos). */
    val onZoom: (steps: Int) -> Boolean = { false },
)

/**
 * Hardware keyboard shortcuts and Ctrl+scroll for the screens of the activity (SPEC §6.6). As iOS §17.1.5
 * (`hardwareKeys`), the keys reach the screen on top without a focused view: the activity hands every key to
 * [dispatch] before the view hierarchy. Screens register with [KeyShortcuts]; the last one registered gets the keys
 * first. Main thread only.
 */
class HardwareKeys {
    private val handlers = mutableListOf<KeyHandler>()
    private val consumedDowns = mutableSetOf<Int>()
    private var scrolled = 0f

    /** Adds [handler] on top; returns how to remove it. */
    fun add(handler: KeyHandler): () -> Unit {
        handlers += handler
        return { handlers -= handler }
    }

    fun onKey(press: KeyPress): Boolean = handlers.asReversed().any { it.onKey(press) }

    /**
     * Ctrl and the scroll wheel: [amount] is the wheel's vertical axis (positive: away from the user, zoom in).
     * Touchpads send small amounts; a step needs a whole notch.
     */
    fun onZoomScroll(amount: Float): Boolean {
        if (handlers.isEmpty()) return false
        scrolled += amount
        if (abs(scrolled) < 1f) return true
        val steps = scrolled.sign.toInt()
        scrolled = 0f
        return handlers.asReversed().any { it.onZoom(steps) }
    }

    /** The shortcut lists of the registered screens, the one on top first. */
    fun groups(): List<ShortcutGroup> = handlers.asReversed().mapNotNull { it.group() }

    /**
     * A key from the activity. Keys with Meta belong to the system. Letters without Ctrl are left to a focused text
     * field ([textFocused]). The release of a key whose press was handled is swallowed too.
     */
    fun dispatch(event: KeyEvent, textFocused: Boolean = false): Boolean {
        val press = KeyPress(event.keyCode, event.isCtrlPressed, event.isShiftPressed, event.isAltPressed)
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                val handled = !event.isMetaPressed && !(textFocused && !press.ctrl) && onKey(press)
                if (handled) consumedDowns += event.keyCode else consumedDowns -= event.keyCode
                handled
            }

            KeyEvent.ACTION_UP -> consumedDowns.remove(event.keyCode)

            else -> false
        }
    }

    /** A scroll from a mouse or touchpad: with Ctrl it zooms instead of scrolling. */
    fun dispatchGenericMotion(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_SCROLL) return false
        if (!event.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) return false
        if (event.metaState and KeyEvent.META_CTRL_ON == 0) return false
        val amount = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
        return amount != 0f && onZoomScroll(amount)
    }

    /** For `Activity.onProvideKeyboardShortcuts`: the list behind Meta+/ (SPEC §6.6). */
    fun keyboardShortcutGroups(): List<KeyboardShortcutGroup> = groups().map { group ->
        KeyboardShortcutGroup(
            group.title,
            group.shortcuts.map { shortcut ->
                var modifiers = 0
                if (shortcut.ctrl) modifiers = modifiers or KeyEvent.META_CTRL_ON
                if (shortcut.shift) modifiers = modifiers or KeyEvent.META_SHIFT_ON
                KeyboardShortcutInfo(shortcut.label, shortcut.keyCode, modifiers)
            },
        )
    }
}

/** The activity's [HardwareKeys]; null in previews and tests that do not provide one. */
val LocalHardwareKeys = staticCompositionLocalOf<HardwareKeys?> { null }

/**
 * Registers the keys of a screen while it is in the composition (SPEC §6.6).
 *
 * @param group the screen's entry in the system's shortcut list
 * @param onZoom Ctrl and the scroll wheel, in zoom steps (positive: larger photos)
 * @param onKey returns whether the key was used; unused keys go on to the views
 *
 * A screen covered by another one ([LocalCovered], for example the viewer under "Share via Nextcloud") gets no keys.
 */
@Composable
fun KeyShortcuts(group: ShortcutGroup?, onZoom: (Int) -> Boolean = { false }, onKey: (KeyPress) -> Boolean) {
    val keys = LocalHardwareKeys.current ?: return
    if (LocalCovered.current) return
    val currentGroup by rememberUpdatedState(group)
    val currentOnKey by rememberUpdatedState(onKey)
    val currentOnZoom by rememberUpdatedState(onZoom)
    DisposableEffect(keys) {
        val remove = keys.add(KeyHandler({ currentGroup }, { currentOnKey(it) }, { currentOnZoom(it) }))
        onDispose { remove() }
    }
}
