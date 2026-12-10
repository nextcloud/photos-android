/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.abs

/** Plays a film's music; nothing in previews and tests. */
fun interface FilmMusicPlayer {
    /** [time] is the film's clock, [volume] 0…1 (the fades). */
    @Composable
    fun Content(file: File, playing: Boolean, time: () -> Double, volume: () -> Float)

    companion object {
        val None = FilmMusicPlayer { _, _, _, _ -> }
    }
}

/**
 * The music of a memory film (as iOS): it starts with the film, follows its clock (scrubbing, skipping) and loops
 * after its end; it fades in at the start and out with the picture at the end. It mixes with other audio and does
 * not take the audio focus (as the slideshow's music).
 */
@Composable
internal fun FilmMusicPlayback(file: File, playing: Boolean, time: () -> Double, volume: () -> Float) {
    val context = LocalContext.current
    val currentTime by rememberUpdatedState(time)
    val currentVolume by rememberUpdatedState(volume)
    val player = remember(file) {
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                false,
            )
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            repeatMode = Player.REPEAT_MODE_ONE
            this.volume = 0f
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, playing) {
        if (!playing) {
            player.pause()
            return@LaunchedEffect
        }
        player.play()
        while (true) {
            val length = player.duration
            if (length > 0) {
                val expected = (currentTime() * MILLIS).toLong() % length
                if (abs(player.currentPosition - expected) > DRIFT_MS) player.seekTo(expected)
            }
            player.volume = currentVolume()
            delay(STEP_MS)
        }
    }
}

private const val MILLIS = 1_000.0
private const val DRIFT_MS = 250L
private const val STEP_MS = 50L
