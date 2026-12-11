/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.browse

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import okhttp3.OkHttpClient

/**
 * A video full screen (SPEC §9, as iOS TV-4 with the system player): Media3 with its TV controls (play/pause,
 * scrubbing with the D-pad), streamed through the account's HTTP client. Back closes it.
 */
@OptIn(UnstableApi::class)
@Composable
fun TvVideoPlayer(
    url: String,
    client: OkHttpClient,
    startMillis: Long = 0,
    onStopped: (positionMillis: Long, durationMillis: Long) -> Unit = { _, _ -> },
) {
    val stopped by rememberUpdatedState(onStopped)
    val context = LocalContext.current
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    DisposableEffect(url, client) {
        val source = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client))
        val exo = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(source))
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(url), startMillis)
                playWhenReady = true
                prepare()
            }
        player = exo
        onDispose {
            // Where it stopped, for the Watch Next row; the end counts as the whole video.
            val duration = exo.duration.takeIf { it != C.TIME_UNSET } ?: 0
            val position = if (exo.playbackState == Player.STATE_ENDED) duration else exo.currentPosition
            stopped(position, duration)
            exo.release()
            player = null
        }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        factory = { PlayerView(it).apply { useController = true } },
        update = {
            it.player = player
            it.requestFocus()
        },
    )
}
