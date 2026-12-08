/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.slideshow

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.nextcloud.photos.core.domain.memories.MemorySlideshow
import kotlinx.coroutines.delay
import java.io.File

/**
 * The music of a memory slideshow (ME-4, as iOS): the chosen file, looped; it fades in when the slideshow plays and
 * pauses with it. It mixes with other audio and does not take the audio focus (as iOS's `ambient` category).
 */
@Composable
internal fun SlideshowMusicPlayback(file: File, playing: Boolean) {
    val context = LocalContext.current
    val player = remember(file) {
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                false,
            )
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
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
        // Fades in from where it is (silent the first time, the full volume after a pause).
        val start = player.volume
        var elapsed = (start * MemorySlideshow.MUSIC_FADE_IN_MS).toLong()
        while (player.volume < 1f) {
            player.volume = MemorySlideshow.musicVolume(elapsed)
            delay(FADE_STEP_MS)
            elapsed += FADE_STEP_MS
        }
    }
}

private const val FADE_STEP_MS = 50L
