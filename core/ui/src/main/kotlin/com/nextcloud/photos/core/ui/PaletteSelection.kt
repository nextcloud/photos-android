/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import com.nextcloud.photos.core.domain.search.CommandPalette.SelectionCommand

/**
 * The selection of a grid, or the photo of the viewer, for the command palette (SPEC §7.7, as iOS `GridActions`):
 * how many photos, and what can be done with them there. [commands] holds only what that grid or viewer offers now.
 *
 * @param fileIds the selection's own files that can go into an album, for a typed "add to Summer"
 * @param onDone ends the selection once a command ran (as the selection bar does); nothing in the viewer
 * @param rate gives the selection this many stars (a typed "rate 4", SPEC §7.8); null where it can't be rated
 */
class PaletteSelection(
    val count: Int,
    val commands: Map<SelectionCommand, () -> Unit>,
    val fileIds: () -> List<Long> = { emptyList() },
    val onDone: () -> Unit = {},
    val rate: ((Int) -> Unit)? = null,
)

/**
 * The grids and viewers on screen that can tell their selection (SPEC §7.7). As [HardwareKeys], the one registered
 * last is the screen on top; the palette acts on its selection when it opens. Main thread only.
 */
class PaletteSelections {
    private val providers = mutableListOf<() -> PaletteSelection?>()

    /** Adds [provider] on top; returns how to remove it. */
    fun add(provider: () -> PaletteSelection?): () -> Unit {
        providers += provider
        return { providers -= provider }
    }

    /** The selection of the screen on top; null when it has none. */
    fun current(): PaletteSelection? = providers.lastOrNull()?.invoke()?.takeIf { it.count > 0 }
}

/** The activity's [PaletteSelections]; null in previews and tests that do not provide one. */
val LocalPaletteSelections = staticCompositionLocalOf<PaletteSelections?> { null }

/**
 * Tells the command palette the selection of this screen while it is in the composition (SPEC §7.7). A screen covered
 * by another one ([LocalCovered]) does not.
 */
@Composable
fun ProvidePaletteSelection(selection: () -> PaletteSelection?) {
    val selections = LocalPaletteSelections.current ?: return
    if (LocalCovered.current) return
    val current by rememberUpdatedState(selection)
    DisposableEffect(selections) {
        val remove = selections.add { current() }
        onDispose { remove() }
    }
}
