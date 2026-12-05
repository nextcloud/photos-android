/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

/**
 * [header] above [content] that scrolls away when the content scrolls up and comes back once it is scrolled to the top
 * (as a collapsing toolbar). The grid is a RecyclerView: its nested scrolling reaches Compose through the AndroidView.
 */
@Composable
internal fun CollapsingHeader(header: @Composable () -> Unit, content: @Composable () -> Unit) {
    val collapse = rememberSaveable(saver = HeaderCollapse.Saver) { HeaderCollapse() }
    Layout(
        content = {
            Box { header() }
            Box { content() }
        },
        modifier = Modifier.nestedScroll(collapse).clipToBounds(),
    ) { measurables, constraints ->
        val headerPlaceable = measurables[0].measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        collapse.height = headerPlaceable.height
        val shown = (headerPlaceable.height - collapse.hidden.roundToInt()).coerceIn(0, headerPlaceable.height)
        val contentHeight = if (constraints.hasBoundedHeight) (constraints.maxHeight - shown).coerceAtLeast(0) else 0
        val contentPlaceable = measurables[1].measure(
            constraints.copy(minHeight = contentHeight, maxHeight = contentHeight),
        )
        val width = maxOf(headerPlaceable.width, contentPlaceable.width, constraints.minWidth)
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else shown + contentPlaceable.height
        layout(width, height) {
            headerPlaceable.place(0, shown - headerPlaceable.height)
            contentPlaceable.place(0, shown)
        }
    }
}

/** How much of the header is scrolled away, in pixels; it takes scrolling before the content (up) or after (down). */
private class HeaderCollapse(initial: Float = 0f) : NestedScrollConnection {
    var hidden by mutableFloatStateOf(initial)

    /** The header's height from the last layout; not state, layout sets it. */
    var height = 0

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (available.y >= 0f) return Offset.Zero
        return Offset(0f, -take(-available.y))
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (available.y <= 0f) return Offset.Zero
        return Offset(0f, give(available.y))
    }

    /** Hides up to [delta] more; returns how much it hid. */
    private fun take(delta: Float): Float {
        val new = (hidden + delta).coerceAtMost(height.toFloat())
        val used = (new - hidden).coerceAtLeast(0f)
        hidden += used
        return used
    }

    /** Shows up to [delta] more; returns how much it showed. */
    private fun give(delta: Float): Float {
        val used = delta.coerceAtMost(hidden)
        hidden -= used
        return used
    }

    companion object {
        val Saver = Saver<HeaderCollapse, Float>(
            save = { it.hidden },
            restore = { HeaderCollapse(it) },
        )
    }
}
