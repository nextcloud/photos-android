/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.nextcloud.photos.core.model.MotionVideo
import okhttp3.OkHttpClient
import androidx.media3.common.MediaItem as Media3Item

/**
 * Plays a video from the server with the account's OkHttp client, so trusted certificates and SSO apply (SPEC §5.4),
 * or a copy kept offline from its file:// URL (SPEC §7.19), or a file on the device without a client ("Open with",
 * §7.24).
 * Only the visible page holds a player; it is released when the page leaves.
 *
 * @param controls Material controls for videos; off for the motion part of a Live Photo
 * @param clip only this part of the file: the video inside a motion photo
 * @param onDuration the video's duration once known, kept for the grid badge (iOS §5.5.3)
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(
    url: String,
    client: OkHttpClient?,
    playing: Boolean,
    modifier: Modifier = Modifier,
    controls: Boolean = true,
    muted: Boolean = false,
    loop: Boolean = false,
    clip: MotionVideo? = null,
    onEnded: () -> Unit = {},
    onError: () -> Unit = {},
    onDuration: (Long) -> Unit = {},
    /** Effects on the picture (a memory film's colours); none by default. */
    effects: List<Effect> = emptyList(),
    /** Fill the view, cropping (a memory film's motion), instead of fitting. */
    fill: Boolean = false,
) {
    val context = LocalContext.current
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    DisposableEffect(url, client, clip, effects) {
        // Files kept offline and opened from other apps (file://, content://, SPEC §7.19, §7.24) and the server
        // (https) through the account's client, when there is one.
        val http: DataSource.Factory = client?.let { DefaultDataSource.Factory(context, OkHttpDataSource.Factory(it)) }
            ?: DefaultDataSource.Factory(context)
        val source = clip?.let { ClippedDataSource.Factory(http, it) } ?: http
        val exo = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(source))
            .build()
            .apply {
                setMediaItem(Media3Item.fromUri(url))
                if (effects.isNotEmpty()) setVideoEffects(effects)
                volume = if (muted) 0f else 1f
                repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED) onEnded()
                        if (state == Player.STATE_READY && duration != C.TIME_UNSET) onDuration(duration)
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        onError()
                    }
                })
                prepare()
            }
        player = exo
        onDispose {
            exo.release()
            player = null
        }
    }
    LaunchedEffect(player, playing) { player?.playWhenReady = playing }
    AndroidView(
        modifier = modifier,
        factory = {
            PlayerView(it).apply {
                useController = controls
                if (fill) resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            }
        },
        update = { it.player = player },
    )
}
