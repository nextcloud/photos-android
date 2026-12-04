/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.zoom

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.feature.library.R

/**
 * The floating Years · Months · Days · All Photos picker, hidden while selecting (SPEC §6.4, iOS §15.5 Picker).
 *
 * Segments are as wide as their words when they fit. On a narrow screen, in a language with long words or with large
 * fonts, labels of several words wrap to two lines at a space ("Toutes les / photos"); when even single words do not
 * fit (font scale 2) the picker scrolls sideways with the chosen level in view. The text is never shrunk below the
 * user's font size and never cut.
 */
@Composable
internal fun ZoomPicker(
    level: LibraryZoomLevel,
    onSelect: (LibraryZoomLevel) -> Unit,
    modifier: Modifier = Modifier,
    /** The segments' words; tests pass other languages' words here (translations come from Transifex). */
    labels: @Composable (LibraryZoomLevel) -> String = { stringResource(it.label()) },
) {
    val options = LibraryZoomLevel.entries
    val texts = options.map { labels(it) }
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val segmentPadding = with(density) { SEGMENT_PADDING.roundToPx() }
    val widths = remember(texts, style, density) {
        fun width(text: String) = measurer.measure(text, style, softWrap = false, maxLines = 1).size.width
        texts.map { text ->
            SegmentWidth(
                natural = width(text) + 2 * segmentPadding,
                word = text.split(' ').maxOf { width(it) } + 2 * segmentPadding,
            )
        }
    }
    val description = stringResource(R.string.library_zoom_picker)
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val chrome = with(density) { (PICKER_PADDING * 2 + DIVIDER * (options.size - 1) + BORDER * 2).roundToPx() }
        val available = constraints.maxWidth - chrome
        val fit = PickerFit.of(widths, available)
        val layout = fit.layout
        val scroll = rememberScrollState()
        LaunchedEffect(layout, level) {
            if (layout == PickerLayout.SCROLLING) scroll.reveal(widths, options.indexOf(level), available)
        }
        Surface(
            modifier = Modifier.semantics { contentDescription = description },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = PICKER_ELEVATION,
            shadowElevation = PICKER_ELEVATION,
        ) {
            val row = if (layout == PickerLayout.SCROLLING) {
                Modifier.width(with(density) { (available + chrome).toDp() })
            } else {
                Modifier
            }
            Row(
                row.padding(PICKER_PADDING)
                    .height(IntrinsicSize.Min)
                    .clip(CircleShape)
                    .border(BORDER, MaterialTheme.colorScheme.outline, CircleShape)
                    .let { if (layout == PickerLayout.SCROLLING) it.horizontalScroll(scroll) else it }
                    .selectableGroup(),
            ) {
                options.forEachIndexed { index, option ->
                    if (index > 0) {
                        Box(Modifier.width(DIVIDER).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
                    }
                    val size = Modifier.width(with(density) { fit.widths[index].toDp() })
                    Segment(texts[index], option == level, style, size) { onSelect(option) }
                }
            }
        }
    }
}

@Composable
private fun Segment(text: String, selected: Boolean, style: TextStyle, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .fillMaxHeight()
            .heightIn(min = SEGMENT_HEIGHT)
            .background(if (selected) colors.secondaryContainer else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = SEGMENT_PADDING, vertical = SEGMENT_VERTICAL_PADDING),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = style,
            color = if (selected) colors.onSecondaryContainer else colors.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

/** A segment's width on one line, and that of its longest word (the least it can wrap to), padding included. */
internal data class SegmentWidth(val natural: Int, val word: Int)

internal enum class PickerLayout {
    /** Each segment as wide as its words. */
    NATURAL,

    /** Too narrow for that: each segment at least as wide as its longest word, labels wrap at a space. */
    SHARED,

    /** Too wide even with wrapping: natural widths, scrolling sideways. */
    SCROLLING,
}

/** How the picker fits into [PickerFit.layout], with each segment's width in pixels. */
internal data class PickerFit(val layout: PickerLayout, val widths: List<Int>) {
    companion object {
        fun of(segments: List<SegmentWidth>, available: Int): PickerFit {
            val natural = segments.map { it.natural }
            val words = segments.sumOf { it.word }
            if (natural.sum() <= available) return PickerFit(PickerLayout.NATURAL, natural)
            if (words > available) return PickerFit(PickerLayout.SCROLLING, natural)
            // Each keeps its longest word; the rest goes to the segments that wrap, in proportion to what they lose.
            val spare = available - words
            val wrapping = segments.sumOf { it.natural - it.word }
            return PickerFit(
                PickerLayout.SHARED,
                segments.map { it.word + (spare.toLong() * (it.natural - it.word) / wrapping).toInt() },
            )
        }
    }
}

/** Scrolls so that the segment at [index] is centred. */
private suspend fun ScrollState.reveal(widths: List<SegmentWidth>, index: Int, available: Int) {
    val start = widths.take(index).sumOf { it.natural }
    animateScrollTo((start - (available - widths[index].natural) / 2).coerceIn(0, maxValue))
}

private fun LibraryZoomLevel.label() = when (this) {
    LibraryZoomLevel.YEARS -> R.string.library_zoom_years
    LibraryZoomLevel.MONTHS -> R.string.library_zoom_months
    LibraryZoomLevel.DAYS -> R.string.library_zoom_days
    LibraryZoomLevel.ALL -> R.string.library_zoom_all
}

private val PICKER_PADDING = 4.dp
private val PICKER_ELEVATION = 3.dp
private val BORDER = 1.dp
private val DIVIDER = 1.dp
private val SEGMENT_PADDING = 12.dp
private val SEGMENT_VERTICAL_PADDING = 6.dp
private val SEGMENT_HEIGHT = 40.dp
