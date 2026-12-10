/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.slideshow

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nextcloud.photos.core.domain.memories.MemorySlideshow
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.tv.images.LocalTvImages
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date

/**
 * A full-screen slideshow (SPEC §9, as iOS TV-5): photos only, a cross-dissolve and a slow drift (none when the
 * system's animations are off); landscape photos fill the screen, others are shown whole over a blurred copy. The
 * title and dates are over the first photo. Play/Pause pauses, left and right skip, the centre button shows where
 * and when. The screen stays on while it plays. [clock] adds the time and date in large type (family slideshow).
 */
@Composable
fun TvSlideshow(
    source: TvSlideshowSource,
    intervalSeconds: Int,
    clock: Boolean = false,
    autoPlay: Boolean = true,
    onStep: (Long) -> Unit = {},
) {
    var step by remember(source) { mutableLongStateOf(source.start) }
    var paused by remember { mutableStateOf(!autoPlay) }
    var showsInfo by remember { mutableStateOf(false) }
    val reducedMotion = reducedMotion()
    val photo = source.photoAt(step)
    val focus = remember { FocusRequester() }
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(step, paused, intervalSeconds) {
        onStep(step)
        if (paused) return@LaunchedEffect
        delay(intervalSeconds * MILLIS)
        step++
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause, Key.Spacebar -> paused = !paused
                    Key.DirectionRight, Key.MediaNext -> step++
                    Key.DirectionLeft, Key.MediaPrevious -> step = (step - 1).coerceAtLeast(0)
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> showsInfo = !showsInfo
                    else -> return@onKeyEvent false
                }
                true
            }
            .focusable(),
    ) {
        Crossfade(
            targetState = photo,
            animationSpec = tween(MemorySlideshow.crossfadeMs(reducedMotion)),
            label = "slide",
        ) { slide ->
            if (slide != null) Slide(slide, reducedMotion, intervalSeconds)
        }
        Overlay(
            source = source,
            photo = photo,
            first = step == source.start,
            showsInfo = showsInfo,
            paused = paused,
            clock = clock,
            modifier = Modifier.align(Alignment.BottomStart),
        )
    }
}

@Composable
private fun Slide(photo: TimelineEntry, reducedMotion: Boolean, intervalSeconds: Int) {
    val scale = remember(photo.fileId) { Animatable(1f) }
    LaunchedEffect(photo.fileId, reducedMotion) {
        scale.animateTo(
            MemorySlideshow.driftScale(reducedMotion),
            tween((intervalSeconds * MILLIS + DRIFT_EXTRA_MS).toInt(), easing = LinearEasing),
        )
    }
    val images = LocalTvImages.current
    val landscape = (photo.width ?: 0) >= (photo.height ?: 0)
    Box(Modifier.fillMaxSize()) {
        if (!landscape && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            images.Preview(
                photo.fileId,
                photo.etag,
                photo.blurHash,
                BACKDROP_PIXELS,
                ContentScale.Crop,
                Modifier.fillMaxSize().blur(BLUR.dp).graphicsLayer { alpha = BACKDROP_ALPHA },
            )
        }
        images.Preview(
            photo.fileId,
            photo.etag,
            photo.blurHash,
            PHOTO_PIXELS,
            if (landscape) ContentScale.Crop else ContentScale.Fit,
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            },
        )
    }
}

@Composable
private fun Overlay(
    source: TvSlideshowSource,
    photo: TimelineEntry?,
    first: Boolean,
    showsInfo: Boolean,
    paused: Boolean,
    clock: Boolean,
    modifier: Modifier,
) {
    val now by produceState(System.currentTimeMillis(), clock) {
        while (clock) {
            value = System.currentTimeMillis()
            delay(CLOCK_TICK_MILLIS)
        }
    }
    val lines = buildList {
        if (clock) {
            add(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(now)) to MaterialTheme.typography.displayLarge)
            add(DateFormat.getDateInstance(DateFormat.FULL).format(Date(now)) to MaterialTheme.typography.headlineSmall)
        }
        if (first && !clock) {
            source.title?.let { add(it to MaterialTheme.typography.displaySmall) }
            source.subtitle?.let { add(it to MaterialTheme.typography.titleLarge) }
        }
        if (showsInfo && photo != null) {
            // Where it was taken when the camera wrote the offset (TL-2), else in the TV's time zone.
            val zone = photo.captureOffset?.let { ZoneOffset.ofTotalSeconds(it) } ?: ZoneId.systemDefault()
            val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)
                .format(Instant.ofEpochSecond(photo.captureTime).atZone(zone))
            add(date to MaterialTheme.typography.titleLarge)
        }
        if (paused) add("❚❚" to MaterialTheme.typography.titleLarge)
    }
    if (lines.isEmpty()) return
    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = SHADE))))
            .padding(horizontal = 64.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        lines.forEach { (text, style) -> Text(text, style = style, color = Color.White) }
    }
}

/** The system's animations are off (the Android counterpart of Reduce Motion). */
@Composable
private fun reducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

private const val MILLIS = 1000L
private const val DRIFT_EXTRA_MS = 1_500L
private const val PHOTO_PIXELS = 4096
private const val BACKDROP_PIXELS = 256
private const val BLUR = 40
private const val BACKDROP_ALPHA = 0.5f
private const val SHADE = 0.6f
private const val CLOCK_TICK_MILLIS = 10_000L
