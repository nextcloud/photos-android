/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wear.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import com.nextcloud.photos.core.domain.companion.WatchDigestPlan
import com.nextcloud.photos.core.model.WatchDigest
import com.nextcloud.photos.wear.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Decodes a photo of the digest by file name to at most the given pixels. */
typealias WatchPhotos = (file: String, maxEdge: Int) -> Bitmap?

/**
 * The watch app (SPEC §10, as iOS's watch app): vertical pages (crown or swipe) Photo of the day, On this day (or the
 * memory's title) and Favourites; a tap on a photo opens a full-screen pager of its page.
 */
@Composable
fun WatchApp(
    digest: WatchDigest?,
    today: LocalDate,
    photos: WatchPhotos,
    zone: ZoneId = ZoneId.systemDefault(),
    timeText: @Composable () -> Unit = { TimeText() },
) {
    MaterialTheme {
        AppScaffold(timeText = timeText) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                when {
                    digest == null -> Message(stringResource(R.string.no_digest_message))
                    digest.locked -> Message(stringResource(R.string.locked_message))
                    digest.signedOut -> Message(stringResource(R.string.signed_out_message))
                    else -> Pages(digest, today, zone, photos)
                }
            }
        }
    }
}

private data class Opened(val section: WatchDigest.Section, val index: Int)

@Composable
private fun Pages(digest: WatchDigest, today: LocalDate, zone: ZoneId, photos: WatchPhotos) {
    // Yesterday's On this day is not today's: until the phone sends a new digest, only the favourites stay.
    val current = digest.day == today.toEpochDay()
    val onThisDay = if (current) digest.photos(WatchDigest.Section.ON_THIS_DAY) else emptyList()
    val favorites = digest.photos(WatchDigest.Section.FAVORITES)
    val photoOfTheDay = WatchDigestPlan.photoOfTheDay(digest, today)
    var opened by rememberSaveable(stateSaver = OpenedSaver) { mutableStateOf<Opened?>(null) }

    val open = opened
    if (open != null) {
        BackHandler { opened = null }
        val list = if (open.section == WatchDigest.Section.ON_THIS_DAY) onThisDay else favorites
        FullScreenPager(list, open.index, today, zone, photos)
        return
    }
    if (photoOfTheDay == null && onThisDay.isEmpty() && favorites.isEmpty()) {
        Message(stringResource(R.string.empty_message))
        return
    }
    val pages = buildList {
        photoOfTheDay?.let { add(Page.PhotoOfTheDay(it)) }
        if (onThisDay.isNotEmpty()) {
            val years = onThisDay.map { WatchDigestPlan.yearsAgo(it, today, zone) }.distinct().singleOrNull()
            add(Page.Grid(WatchDigest.Section.ON_THIS_DAY, digest.onThisDayTitle, years, onThisDay))
        }
        if (favorites.isNotEmpty()) add(Page.Grid(WatchDigest.Section.FAVORITES, null, null, favorites))
    }
    val pagerState = rememberPagerState { pages.size }
    VerticalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { index ->
        when (val page = pages[index]) {
            is Page.PhotoOfTheDay -> PhotoOfTheDay(page.photo, current, today, zone, photos)
            is Page.Grid -> PhotoGrid(page, photos) { opened = Opened(page.section, it) }
        }
    }
}

private sealed interface Page {
    data class PhotoOfTheDay(val photo: WatchDigest.Photo) : Page

    data class Grid(
        val section: WatchDigest.Section,
        val title: String?,
        val years: Int?,
        val photos: List<WatchDigest.Photo>,
    ) : Page
}

@Composable
private fun PhotoOfTheDay(
    photo: WatchDigest.Photo,
    current: Boolean,
    today: LocalDate,
    zone: ZoneId,
    photos: WatchPhotos,
) {
    val years = WatchDigestPlan.yearsAgo(photo, today, zone)
        .takeIf { current && photo.section == WatchDigest.Section.ON_THIS_DAY && it > 0 }
    val title = years?.let { pluralStringResource(R.plurals.years_ago, it, it) }
        ?: stringResource(R.string.photo_of_the_day)
    Box(Modifier.fillMaxSize()) {
        Photo(photo, photos, FULL_PIXELS, zone, Modifier.fillMaxSize())
        Caption(title, photo.place, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun PhotoGrid(page: Page.Grid, photos: WatchPhotos, onOpen: (Int) -> Unit) {
    val title = when (page.section) {
        WatchDigest.Section.FAVORITES -> stringResource(R.string.favorites)

        // "3 years ago" when all are of one year (as iOS), else the digest's heading.
        WatchDigest.Section.ON_THIS_DAY -> page.years?.takeIf { it > 0 }
            ?.let { pluralStringResource(R.plurals.years_ago, it, it) }
            ?: page.title
            ?: stringResource(R.string.on_this_day)
    }
    // Round screens: the corners are cut off, so the grid keeps away from them.
    val inset = (LocalConfiguration.current.screenWidthDp * EDGE_INSET).dp
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(horizontal = inset, vertical = inset),
        horizontalArrangement = Arrangement.spacedBy(GAP.dp),
        verticalArrangement = Arrangement.spacedBy(GAP.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        items(page.photos.size) { index ->
            Photo(
                page.photos[index],
                photos,
                TILE_PIXELS,
                ZoneId.systemDefault(),
                Modifier
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(CORNER.dp))
                    .clickable { onOpen(index) },
            )
        }
    }
}

@Composable
private fun FullScreenPager(
    list: List<WatchDigest.Photo>,
    start: Int,
    today: LocalDate,
    zone: ZoneId,
    photos: WatchPhotos,
) {
    val pagerState = rememberPagerState(initialPage = start.coerceIn(0, (list.size - 1).coerceAtLeast(0))) { list.size }
    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { index ->
        val photo = list[index]
        val years = WatchDigestPlan.yearsAgo(photo, today, zone).takeIf { it > 0 }
        Box(Modifier.fillMaxSize()) {
            Photo(photo, photos, FULL_PIXELS, zone, Modifier.fillMaxSize())
            Caption(
                years?.let { pluralStringResource(R.plurals.years_ago, it, it) } ?: date(photo, zone),
                stringResource(R.string.photo_position, index + 1, list.size),
                Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun Photo(photo: WatchDigest.Photo, photos: WatchPhotos, maxEdge: Int, zone: ZoneId, modifier: Modifier) {
    val bitmap by produceState<Bitmap?>(null, photo.file) {
        value = withContext(Dispatchers.IO) { photos(photo.file, maxEdge) }
    }
    val description = stringResource(R.string.photo_description, date(photo, zone))
    val current = bitmap
    if (current == null) {
        Box(modifier.background(Color.DarkGray).semantics { contentDescription = description })
    } else {
        Image(
            remember(current) { current.asImageBitmap() },
            contentDescription = description,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    }
}

@Composable
private fun Caption(title: String, subtitle: String?, modifier: Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = SHADE))))
            .padding(start = SIDE.dp, end = SIDE.dp, top = SIDE.dp, bottom = BOTTOM.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1)
        subtitle?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(SIDE.dp), contentAlignment = Alignment.Center) {
        Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun date(photo: WatchDigest.Photo, zone: ZoneId): String {
    val at = photo.offset?.let { ZoneOffset.ofTotalSeconds(it) } ?: zone
    return DateTimeFormatter.ofLocalizedDate(
        FormatStyle.MEDIUM,
    ).format(Instant.ofEpochSecond(photo.captureTime).atZone(at))
}

private val OpenedSaver = androidx.compose.runtime.saveable.Saver<Opened?, List<Any>>(
    save = { opened -> opened?.let { listOf(it.section.name, it.index) } ?: emptyList() },
    restore = { saved ->
        if (saved.size == 2) Opened(WatchDigest.Section.valueOf(saved[0] as String), saved[1] as Int) else null
    },
)

private const val FULL_PIXELS = 480
private const val TILE_PIXELS = 240
private const val EDGE_INSET = 0.12f
private const val GAP = 4
private const val CORNER = 12
private const val SIDE = 24
private const val BOTTOM = 20
private const val SHADE = 0.7f
