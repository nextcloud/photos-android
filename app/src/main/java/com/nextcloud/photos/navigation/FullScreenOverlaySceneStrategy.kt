/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import com.nextcloud.photos.core.ui.LocalCovered

/**
 * Shows an entry marked with [overlay] over the entries below it, which stay composed and laid out: the viewer over the
 * grid, so that the grid keeps its scroll position and the photo can fly back into its tile (SPEC §6.2). The overlay
 * draws and animates itself.
 */
class FullScreenOverlaySceneStrategy<T : Any> : SceneStrategy<T> {
    override fun SceneStrategyScope<T>.calculateScene(entries: List<NavEntry<T>>): Scene<T>? {
        val last = entries.lastOrNull() ?: return null
        if (last.metadata[OVERLAY_KEY] != true || entries.size < 2) return null
        return FullScreenOverlayScene(last, entries.dropLast(1), onBack)
    }

    companion object {
        private const val OVERLAY_KEY = "photos.fullScreenOverlay"

        /** Metadata of an entry shown over the screen below it. */
        fun overlay(): Map<String, Any> = mapOf(OVERLAY_KEY to true)

        fun isOverlay(entry: NavEntry<*>): Boolean = entry.metadata[OVERLAY_KEY] == true
    }
}

private class FullScreenOverlayScene<T : Any>(
    private val entry: NavEntry<T>,
    below: List<NavEntry<T>>,
    private val onBack: () -> Unit,
) : OverlayScene<T> {
    override val key: Any = entry.contentKey
    override val entries: List<NavEntry<T>> = listOf(entry)
    override val previousEntries: List<NavEntry<T>> = below
    override val overlaidEntries: List<NavEntry<T>> = below
    override val content: @Composable () -> Unit = {
        // NavDisplay leaves back to overlay scenes. The overlay's own handler (the viewer's close animation) comes
        // first; this one closes it when that one is off, so back never reaches the activity and leaves the app.
        BackHandler { onBack() }
        entry.Content()
    }

    override fun equals(other: Any?): Boolean =
        other is FullScreenOverlayScene<*> && other.entry == entry && other.overlaidEntries == overlaidEntries

    override fun hashCode(): Int = 31 * entry.hashCode() + overlaidEntries.hashCode()
}

/**
 * Hides the entries under a full-screen overlay from TalkBack while [overlayShown] (they stay on screen beneath it)
 * and tells their grids and keys through [LocalCovered]. With overlays on overlays (the viewer under "Share via
 * Nextcloud"), only the one whose content key is [topKey] stays uncovered.
 */
fun <T : Any> coveredByOverlayDecorator(
    overlayShown: State<Boolean>,
    topKey: State<Any?> = mutableStateOf(null),
): NavEntryDecorator<T> = NavEntryDecorator(onPop = {}) { entry ->
    val top = topKey.value
    val covered = overlayShown.value &&
        (!FullScreenOverlaySceneStrategy.isOverlay(entry) || (top != null && entry.contentKey != top))
    CompositionLocalProvider(LocalCovered provides covered) {
        // The same Box either way, so that the entry's state survives the overlay.
        Box(if (covered) Modifier.clearAndSetSemantics {} else Modifier) { entry.Content() }
    }
}

/**
 * Opens [route] as the detail of the last list entry (by [isList]): a detail open next to the list is replaced rather
 * than stacked, so back returns to the list (SPEC §6.1 list-detail). Without a list entry [route] is pushed.
 */
fun <T> MutableList<T>.openDetail(route: T, isList: (T) -> Boolean) {
    val list = indexOfLast(isList)
    if (list >= 0) {
        while (lastIndex > list) removeAt(lastIndex)
    }
    add(route)
}
