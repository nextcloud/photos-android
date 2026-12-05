/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.zoom

import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.nextcloud.photos.core.domain.zoom.SummaryBucket
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.feature.library.R
import com.nextcloud.photos.feature.library.grid.HeaderLabels
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import java.text.NumberFormat
import java.time.YearMonth

/**
 * Years, months or days as cards over the grid (SPEC §6.4): years and months show their key photo with the date over
 * it, days their date, count and a mosaic of their best photos. The columns adapt to the width. Their photos report
 * where they are for the morph between the levels ([LocalLevelPhotos]).
 */
@Composable
internal fun SummaryLevel(
    level: LibraryZoomLevel,
    buckets: List<SummaryBucket>,
    images: TileImageLoader,
    labels: HeaderLabels,
    state: LazyGridState,
    actions: SummaryActions,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (level == LibraryZoomLevel.MONTHS) MONTH_MIN_WIDTH else WIDE_MIN_WIDTH),
        state = state,
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        contentPadding = PaddingValues(
            start = CARD_SPACING,
            end = CARD_SPACING,
            top = CARD_SPACING,
            bottom = CARD_SPACING + bottomPadding,
        ),
        horizontalArrangement = Arrangement.spacedBy(CARD_SPACING),
        verticalArrangement = Arrangement.spacedBy(if (level == LibraryZoomLevel.DAYS) DAY_SPACING else CARD_SPACING),
    ) {
        // Keys by position: a day can repeat when the index is not strictly in time order.
        items(buckets, key = { it.range.first }) {
            when (level) {
                LibraryZoomLevel.YEARS -> YearCard(it, images, onClick = { actions.openBucket(it) })
                LibraryZoomLevel.MONTHS -> MonthCard(it, images, labels, onClick = { actions.openBucket(it) })
                LibraryZoomLevel.DAYS, LibraryZoomLevel.ALL -> DayCard(it, images, labels, actions)
            }
        }
    }
}

@Composable
internal fun YearCard(bucket: SummaryBucket, images: TileImageLoader, onClick: () -> Unit) {
    PhotoCard(bucket.key, images, YEAR_ASPECT, YEAR_CORNER, onClick) {
        Text(
            bucket.year.toString(),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
        Text(countText(bucket.count), style = MaterialTheme.typography.titleSmall, color = Color.White)
    }
}

@Composable
internal fun MonthCard(bucket: SummaryBucket, images: TileImageLoader, labels: HeaderLabels, onClick: () -> Unit) {
    PhotoCard(bucket.key, images, 1f, MONTH_CORNER, onClick) {
        Text(
            labels.month(YearMonth.from(bucket.date)),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A key photo filling the card, with a scrim at the bottom and the date over it. */
@Composable
private fun PhotoCard(
    key: TimelineEntry,
    images: TileImageLoader,
    aspect: Float,
    corner: Dp,
    onClick: () -> Unit,
    caption: @Composable () -> Unit,
) {
    Box(
        Modifier.fillMaxWidth().aspectRatio(aspect).clip(RoundedCornerShape(corner)).clickable(onClick = onClick),
    ) {
        EntryImage(key, images, Modifier.fillMaxSize().zoomPhoto(key))
        Box(
            Modifier.fillMaxSize().zoomCaption(key.fileId).background(
                Brush.verticalGradient(SCRIM_START to Color.Transparent, 1f to Color.Black.copy(alpha = SCRIM_ALPHA)),
            ),
        ) {
            Column(Modifier.align(Alignment.BottomStart).padding(CAPTION_PADDING)) { caption() }
        }
    }
}

/** A day: its date and count (tap: All Photos at the day), then one large and two small photos. */
@Composable
internal fun DayCard(bucket: SummaryBucket, images: TileImageLoader, labels: HeaderLabels, actions: SummaryActions) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(onClickLabel = stringResource(R.string.library_zoom_open_day)) { actions.openDay(bucket) }
                .padding(vertical = DAY_TITLE_PADDING),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(DAY_TITLE_GAP),
        ) {
            Text(
                labels.day(bucket.date),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f, fill = false),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                countText(bucket.count),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        DayMosaic(bucket, images, labels.day(bucket.date), actions::openPhoto)
    }
}

/** One large photo and up to two small ones; the last says "+N" when the day has more. */
@Composable
private fun DayMosaic(bucket: SummaryBucket, images: TileImageLoader, day: String, onPhoto: (TimelineEntry) -> Unit) {
    val photos = bucket.highlights.ifEmpty { listOf(bucket.key) }
    val more = bucket.count - photos.size
    Row(
        Modifier.fillMaxWidth().aspectRatio(MOSAIC_ASPECT).clip(RoundedCornerShape(DAY_CORNER)),
        horizontalArrangement = Arrangement.spacedBy(MOSAIC_GAP),
    ) {
        MosaicPhoto(photos[0], images, day, onPhoto, if (photos.size == 1) more else 0, Modifier.weight(LARGE_WEIGHT))
        if (photos.size > 1) {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(MOSAIC_GAP)) {
                photos.drop(1).forEachIndexed { index, entry ->
                    val last = index == photos.size - 2
                    MosaicPhoto(entry, images, day, onPhoto, if (last) more else 0, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun MosaicPhoto(
    entry: TimelineEntry,
    images: TileImageLoader,
    day: String,
    onPhoto: (TimelineEntry) -> Unit,
    more: Int,
    modifier: Modifier,
) {
    // A tap opens the photo in the viewer (SPEC §6.4); TalkBack says which day's photo it is.
    val description = stringResource(R.string.library_tile_photo, day)
    Box(modifier.fillMaxSize().semantics { contentDescription = description }.clickable { onPhoto(entry) }) {
        EntryImage(entry, images, Modifier.fillMaxSize().zoomPhoto(entry))
        if (more > 0) {
            Box(
                Modifier.fillMaxSize().zoomCaption(entry.fileId).background(Color.Black.copy(alpha = MORE_SCRIM_ALPHA)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.library_zoom_more, NumberFormat.getIntegerInstance().format(more)),
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                )
            }
        }
    }
}

/** A preview through the grid's own image loading (Coil 3, BlurHash while loading), in a plain ImageView. */
@Composable
private fun EntryImage(entry: TimelineEntry, images: TileImageLoader, modifier: Modifier) {
    BoxWithConstraints(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        val sizePx = maxOf(constraints.maxWidth, constraints.maxHeight)
        AndroidView(
            factory = { context -> ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
            update = { view -> images.load(view, entry, sizePx) },
            onReset = { view -> images.clear(view) },
            onRelease = { view -> images.clear(view) },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun countText(count: Int) =
    pluralStringResource(R.plurals.library_zoom_count, count, NumberFormat.getIntegerInstance().format(count))

private val WIDE_MIN_WIDTH = 320.dp
private val MONTH_MIN_WIDTH = 160.dp
private val CARD_SPACING = 12.dp
private val DAY_SPACING = 20.dp
private val YEAR_CORNER = 14.dp
private val MONTH_CORNER = 10.dp
private val DAY_CORNER = 6.dp
private val CAPTION_PADDING = 12.dp
private val DAY_TITLE_PADDING = 6.dp
private val DAY_TITLE_GAP = 8.dp
private val MOSAIC_GAP = 2.dp
private const val YEAR_ASPECT = 1.5f
private const val MOSAIC_ASPECT = 1.5f
private const val LARGE_WEIGHT = 2f
private const val SCRIM_START = 0.45f
private const val SCRIM_ALPHA = 0.6f
private const val MORE_SCRIM_ALPHA = 0.45f
