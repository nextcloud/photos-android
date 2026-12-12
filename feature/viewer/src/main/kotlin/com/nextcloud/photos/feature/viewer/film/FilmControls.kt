/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.model.FilmChoice
import com.nextcloud.photos.core.model.FilmSoundtrack
import com.nextcloud.photos.core.model.FilmStyle
import com.nextcloud.photos.core.ui.KeyBinding
import com.nextcloud.photos.core.ui.KeyMap
import com.nextcloud.photos.core.ui.KeyShortcuts
import com.nextcloud.photos.feature.viewer.R
import kotlin.math.roundToLong

/**
 * The film's controls: close, title, mute, style menu at the top; scrubber and transport at the bottom. [menu] takes
 * the style menu's place (Through the years has its own).
 */
@Composable
@Suppress("LongParameterList")
internal fun FilmControls(
    title: String,
    time: Double,
    duration: Double,
    playing: Boolean,
    ended: Boolean,
    hasSound: Boolean,
    muted: Boolean,
    choice: FilmChoice,
    ownMusic: String?,
    actions: FilmActions,
    menu: (@Composable () -> Unit)? = null,
) {
    val colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White)
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(CONTROL_SHADE, Color.Transparent)))
                .safeDrawingPadding()
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = actions.onClose, colors = colors) {
                Icon(Icons.Default.Close, stringResource(R.string.film_close))
            }
            Text(
                title,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            if (hasSound) {
                IconButton(onClick = actions.onMute, colors = colors) {
                    Icon(
                        if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        stringResource(if (muted) R.string.film_unmute else R.string.film_mute),
                    )
                }
            }
            actions.onExport?.let { export ->
                IconButton(onClick = export, colors = colors) {
                    Icon(Icons.Default.Share, stringResource(R.string.film_export))
                }
            }
            if (menu != null) menu() else StyleMenu(choice, ownMusic, actions.onChoose)
        }
        if (ended) {
            Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = actions.onReplay,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                ) {
                    Icon(Icons.Default.Replay, null, Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.film_play_again))
                }
                actions.onExport?.let { export ->
                    OutlinedButton(
                        onClick = export,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    ) {
                        Icon(Icons.Default.Share, null, Modifier.padding(end = 8.dp))
                        Text(stringResource(R.string.film_export))
                    }
                }
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, CONTROL_SHADE)))
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Scrubber(time, duration, actions.onSeek)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = actions.onPrevious, colors = colors) {
                    Icon(Icons.Default.SkipPrevious, stringResource(R.string.film_previous))
                }
                IconButton(onClick = actions.onPlayPause, colors = colors, modifier = Modifier.size(PLAY_SIZE)) {
                    Icon(
                        if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        stringResource(if (playing) R.string.film_pause else R.string.film_play),
                        modifier = Modifier.size(PLAY_ICON),
                    )
                }
                IconButton(onClick = actions.onNext, colors = colors) {
                    Icon(Icons.Default.SkipNext, stringResource(R.string.film_next))
                }
            }
        }
    }
}

/** The film's position with the elapsed and total time; dragging moves the film (and its music). */
@Composable
private fun Scrubber(time: Double, duration: Double, onSeek: (Double) -> Unit) {
    val position = stringResource(R.string.film_position, clock(time), clock(duration))
    Column {
        Slider(
            value = if (duration > 0) (time / duration).toFloat().coerceIn(0f, 1f) else 0f,
            onValueChange = { onSeek(it * duration) },
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = INACTIVE_TRACK),
            ),
            modifier = Modifier.semantics {
                contentDescription = ""
                stateDescription = position
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(clock(time), color = Color.White, style = MaterialTheme.typography.labelMedium)
            Text(clock(duration), color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** "1:05". */
private fun clock(seconds: Double): String {
    val whole = seconds.coerceAtLeast(0.0).roundToLong()
    return "%d:%02d".format(whole / SECONDS_PER_MINUTE, whole % SECONDS_PER_MINUTE)
}

/** The style and music menu (the wand, as iOS `FilmStyleMenu`). */
@Composable
private fun StyleMenu(choice: FilmChoice, ownMusic: String?, onChoose: (FilmChoice) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val styleName = styleTitle(choice.style)
    Box {
        IconButton(
            onClick = { open = true },
            colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White),
            modifier = Modifier.semantics { stateDescription = styleName },
        ) {
            Icon(Icons.Default.AutoFixHigh, stringResource(R.string.film_style))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuHeader(stringResource(R.string.film_style))
            for (style in FilmStyle.entries) {
                Choice(styleTitle(style), selected = style == choice.style) {
                    open = false
                    onChoose(choice.copy(style = style))
                }
            }
            HorizontalDivider()
            MenuHeader(stringResource(R.string.film_music))
            Choice(
                stringResource(R.string.film_style_music, styleName),
                selected = choice.soundtrack == FilmSoundtrack.STYLE,
            ) {
                open = false
                onChoose(choice.copy(soundtrack = FilmSoundtrack.STYLE))
            }
            if (ownMusic != null) {
                Choice(ownMusic, selected = choice.soundtrack == FilmSoundtrack.MINE) {
                    open = false
                    onChoose(choice.copy(soundtrack = FilmSoundtrack.MINE))
                }
            }
            Choice(stringResource(R.string.film_no_music), selected = choice.soundtrack == FilmSoundtrack.NONE) {
                open = false
                onChoose(choice.copy(soundtrack = FilmSoundtrack.NONE))
            }
        }
    }
}

@Composable
private fun MenuHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun Choice(text: String, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text) },
        onClick = onClick,
        leadingIcon = { if (selected) Icon(Icons.Default.Check, null) else Box(Modifier.size(24.dp)) },
        modifier = Modifier.semantics { if (selected) stateDescription = "" },
    )
}

/** The name of a film style in the user's language. */
@Composable
internal fun styleTitle(style: FilmStyle): String = stringResource(
    when (style) {
        FilmStyle.CINEMATIC -> R.string.film_style_cinematic
        FilmStyle.UPBEAT -> R.string.film_style_upbeat
        FilmStyle.BLACK_AND_WHITE -> R.string.film_style_black_and_white
        FilmStyle.SUPER_EIGHT -> R.string.film_style_super_eight
        FilmStyle.CALM -> R.string.film_style_calm
    },
)

/** ← → segments, Space plays or pauses, M mutes, Escape closes (SPEC §6.6, as iOS). */
@Composable
internal fun FilmKeys(actions: FilmActions) {
    val resources = LocalResources.current
    val title = stringResource(R.string.film_keys_title)
    val group = remember(title, resources) {
        FILM_KEYS.group(title) { key ->
            resources.getString(
                when (key) {
                    FilmKey.PREVIOUS -> R.string.film_previous
                    FilmKey.NEXT -> R.string.film_next
                    FilmKey.PLAY_PAUSE -> R.string.film_play_pause
                    FilmKey.MUTE -> R.string.film_mute
                    FilmKey.CLOSE -> R.string.film_close
                },
            )
        }
    }
    KeyShortcuts(group) { press ->
        when (FILM_KEYS.command(press)) {
            FilmKey.PREVIOUS -> actions.onPrevious()
            FilmKey.NEXT -> actions.onNext()
            FilmKey.PLAY_PAUSE -> actions.onPlayPause()
            FilmKey.MUTE -> actions.onMute()
            FilmKey.CLOSE -> actions.onClose()
            null -> return@KeyShortcuts false
        }
        true
    }
}

private enum class FilmKey { PREVIOUS, NEXT, PLAY_PAUSE, MUTE, CLOSE }

private val FILM_KEYS = KeyMap(
    listOf(
        KeyBinding(FilmKey.PREVIOUS, KeyEvent.KEYCODE_DPAD_LEFT),
        KeyBinding(FilmKey.NEXT, KeyEvent.KEYCODE_DPAD_RIGHT),
        KeyBinding(FilmKey.PLAY_PAUSE, KeyEvent.KEYCODE_SPACE),
        KeyBinding(FilmKey.MUTE, KeyEvent.KEYCODE_M),
        KeyBinding(FilmKey.CLOSE, KeyEvent.KEYCODE_ESCAPE),
    ),
)

private val CONTROL_SHADE = Color.Black.copy(alpha = 0.55f)
private val PLAY_SIZE = 64.dp
private val PLAY_ICON = 40.dp
private const val INACTIVE_TRACK = 0.35f
private const val SECONDS_PER_MINUTE = 60
