/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.tv.R
import com.nextcloud.photos.tv.images.LocalTvImages
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * The TV's viewer (SPEC §9, as iOS TV-4): the photo whole on black; left and right for the previous and next, the
 * centre button or down shows date, place, caption, file name and "n of m", up hides it; a video shows a play symbol
 * and the centre button plays it; Play/Pause starts a slideshow from the photo.
 */
@Composable
fun TvViewer(
    photos: List<TimelineEntry>,
    startFileId: Long,
    details: suspend (Long) -> MediaItem?,
    onPlayVideo: (TimelineEntry) -> Unit,
    onPlaySlideshow: (Long) -> Unit = {},
) {
    if (photos.isEmpty()) return
    var index by rememberSaveable(startFileId) {
        mutableIntStateOf(photos.indexOfFirst { it.fileId == startFileId }.coerceAtLeast(0))
    }
    val current = photos[index.coerceIn(0, photos.size - 1)]
    var showsInfo by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> index = (index - 1).coerceAtLeast(0)

                    Key.DirectionRight -> index = (index + 1).coerceAtMost(photos.size - 1)

                    Key.DirectionDown -> showsInfo = true

                    Key.DirectionUp -> showsInfo = false

                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter ->
                        if (current.kind == MediaKind.VIDEO) onPlayVideo(current) else showsInfo = !showsInfo

                    // Play/Pause plays a video, or a slideshow from this photo (TV-5).
                    Key.MediaPlay, Key.MediaPlayPause ->
                        if (current.kind == MediaKind.VIDEO) onPlayVideo(current) else onPlaySlideshow(current.fileId)

                    else -> return@onKeyEvent false
                }
                true
            }
            .focusable(),
    ) {
        // The 4096 preview, decoded to the screen: the photo whole, never cropped.
        LocalTvImages.current.Preview(
            current.fileId,
            current.etag,
            current.blurHash,
            FULL_PIXELS,
            ContentScale.Fit,
            Modifier.fillMaxSize(),
        )
        if (current.kind == MediaKind.VIDEO) {
            Text(
                "▶",
                style = MaterialTheme.typography.displayLarge,
                color = Color.White,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        if (showsInfo) Info(current, index, photos.size, details, Modifier.align(Alignment.BottomStart))
    }
}

@Composable
private fun Info(
    photo: TimelineEntry,
    index: Int,
    count: Int,
    details: suspend (Long) -> MediaItem?,
    modifier: Modifier,
) {
    var item by remember(photo.fileId) { mutableStateOf<MediaItem?>(null) }
    LaunchedEffect(photo.fileId) { item = details(photo.fileId) }
    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = SHADE))))
            .padding(horizontal = 48.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Where it was taken when the camera wrote the offset (TL-2), else in the TV's time zone.
        val zone = photo.captureOffset?.let { ZoneOffset.ofTotalSeconds(it) } ?: ZoneId.systemDefault()
        val date = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG, FormatStyle.SHORT)
            .format(Instant.ofEpochSecond(photo.captureTime).atZone(zone))
        Text(date, style = MaterialTheme.typography.titleLarge, color = Color.White)
        item?.place?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color.White) }
        item?.caption?.takeIf { it.isNotBlank() }?.let { Text(it, color = Color.White) }
        item?.name?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White) }
        Text(
            stringResource(R.string.tv_viewer_position, index + 1, count),
            style = MaterialTheme.typography.bodySmall,
            color = Color.White,
        )
    }
}

/** The 4096 preview; Coil decodes it to the screen's size. */
internal const val FULL_PIXELS = 4096
private const val SHADE = 0.7f
