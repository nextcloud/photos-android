/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.slideshow

import android.content.Context
import android.view.KeyEvent
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.data.cast.CastState
import com.nextcloud.photos.core.data.memories.SlideshowMusic
import com.nextcloud.photos.core.domain.memories.MemorySlideshow
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.ui.KeyBinding
import com.nextcloud.photos.core.ui.KeyMap
import com.nextcloud.photos.core.ui.KeyShortcuts
import com.nextcloud.photos.core.ui.memories.memoryDateLine
import com.nextcloud.photos.core.ui.memories.memoryTitle
import com.nextcloud.photos.core.ui.rememberReducedMotion
import com.nextcloud.photos.feature.viewer.R
import com.nextcloud.photos.feature.viewer.VideoPlayer
import com.nextcloud.photos.feature.viewer.ViewerImage
import com.nextcloud.photos.feature.viewer.cast.CastButton
import com.nextcloud.photos.feature.viewer.cast.CastControl
import kotlinx.coroutines.delay

/** Plays a video of the slideshow; the app's account client and the server's address come from the ViewModel. */
fun interface SlideshowVideo {
    @Composable
    fun Content(item: MediaItem, playing: Boolean, muted: Boolean, onEnded: () -> Unit, onError: () -> Unit)

    companion object {
        /** No player (previews, tests): videos show their still for the interval. */
        val None = SlideshowVideo { _, _, _, _, onError -> LaunchedEffect(Unit) { onError() } }
    }
}

/** Plays the slideshow's music; nothing in previews and tests. */
fun interface SlideshowMusicPlayer {
    @Composable
    fun Content(music: SlideshowMusic, playing: Boolean)

    companion object {
        val None = SlideshowMusicPlayer { _, _ -> }
    }
}

/** The memory slideshow (ME-4) over the screen it was started from; it closes when the memory is gone. */
@Composable
fun MemorySlideshowRoute(
    memoryId: String,
    image: ViewerImage,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    showOnTv: Boolean = false,
    viewModel: SlideshowViewModel = hiltViewModel<SlideshowViewModel, SlideshowViewModel.Factory>(key = memoryId) {
        it.create(memoryId)
    },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.loaded && state.memory == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    // The slide shown, which follows on the TV while casting.
    var slideItem by remember { mutableStateOf<MediaItem?>(null) }
    val castState by viewModel.castState.collectAsStateWithLifecycle()
    val session = (castState as? CastState.Connected)?.session
    LaunchedEffect(slideItem?.fileId, session) {
        if (session != null) slideItem?.let { viewModel.showOnTv(it) }
    }
    val video = remember(viewModel) {
        SlideshowVideo { item, playing, muted, onEnded, onError ->
            val client by androidx.compose.runtime.produceState<okhttp3.OkHttpClient?>(null) {
                value = viewModel.httpClient()
            }
            val url by androidx.compose.runtime.produceState<String?>(null, item.fileId) {
                value = viewModel.davUrl(item)
            }
            val http = client
            val src = url
            if (http != null && src != null) {
                VideoPlayer(
                    url = src,
                    client = http,
                    playing = playing,
                    controls = false,
                    muted = muted,
                    modifier = Modifier.fillMaxSize(),
                    onEnded = onEnded,
                    onError = onError,
                )
            }
        }
    }
    MemorySlideshow(
        state = state,
        image = image,
        onClose = onClose,
        modifier = modifier,
        video = video,
        musicPlayer = SlideshowMusicPlayer { music, playing -> SlideshowMusicPlayback(music.file, playing) },
        cast = slideshowCast(viewModel, castState, showOnTv),
        onSlideItem = { slideItem = it },
    )
}

/**
 * A memory as a slideshow (ME-4, as iOS's memory player and `SlideshowPlayer`): a title card with the memory's title
 * and dates over its cover, then the photos one after the other, cross-faded, each slowly growing (Ken Burns) unless
 * reduced motion is on (Settings › Accessibility › Remove animations: a short dissolve, no movement). Videos play to
 * their end; a video that cannot be played shows its still for the interval. It starts over after the last photo.
 *
 * Plays by itself, except with TalkBack (the user steps through the slides). A tap shows or hides the controls (they
 * hide by themselves while it plays): close, the music's speaker, previous, play/pause, next; keys ← → Space Escape.
 * The music (if one was chosen) fades in, pauses with the slideshow and loops; the speaker turns it off for this
 * slideshow. The slideshow pauses when the app goes to the background and keeps the screen on while it is shown.
 */
@Composable
fun MemorySlideshow(
    state: SlideshowUiState,
    image: ViewerImage,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    video: SlideshowVideo = SlideshowVideo.None,
    musicPlayer: SlideshowMusicPlayer = SlideshowMusicPlayer.None,
    initialSlide: Int = 0,
    initialControls: Boolean = true,
    cast: CastControl = CastControl.None,
    onSlideItem: (MediaItem?) -> Unit = {},
) {
    val memory = state.memory
    val items = state.items
    val count = MemorySlideshow.slideCount(items.size)
    val reducedMotion = rememberReducedMotion()
    val context = LocalContext.current
    val screenReader = remember(context) { touchExploration(context) }
    var slide by rememberSaveable { mutableStateOf(initialSlide) }
    var playing by rememberSaveable { mutableStateOf(MemorySlideshow.startsPlaying(screenReader)) }
    var controls by remember { mutableStateOf(initialControls) }
    var muted by rememberSaveable { mutableStateOf(false) }
    var stills by remember { mutableStateOf(emptySet<Long>()) }
    if (slide >= count) slide = 0
    val timed = isTimed(items.getOrNull(slide - 1), stills)
    val slideItem = tvItem(items, slide, memory)
    LaunchedEffect(slideItem) { onSlideItem(slideItem) }
    // While casting, the TV plays the sound.
    val silentVideos = silentVideos(state.music != null && !muted, cast.state)
    val next = { slide = MemorySlideshow.next(slide, count) }
    val previous = { slide = MemorySlideshow.previous(slide, count) }

    KeepScreenOn()
    // In the background the slideshow pauses (and the music with it).
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { playing = false }
    SlideshowKeys(
        onPrevious = previous,
        onNext = next,
        onPlayPause = { playing = !playing },
        onClose = onClose,
    )
    // Photos and the title card step on by themselves; videos when they end.
    Timers(
        slide = slide,
        autoStep = playing && timed && items.isNotEmpty(),
        hideControls = controls && playing,
        onStep = next,
        onHideControls = { controls = false },
    )
    state.music?.let { musicPlayer.Content(it, playing && !muted) }

    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                controls = !controls
            }
            .testTag(SLIDESHOW_TAG),
    ) {
        if (memory == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        } else {
            Slides(
                memory = memory,
                items = items,
                slide = slide,
                look = SlideLook(image, video, reducedMotion),
                // With music the videos are silent; the speaker turns the music off, and their sound on.
                video = VideoState(playing, silentVideos, stills),
                onVideoEnded = { index -> if (playing && index == slide) next() },
                onVideoFailed = { stills = stills + it },
            )
        }
        if (controls) {
            Controls(
                title = memory?.let { memoryTitle(it) }.orEmpty(),
                playing = playing,
                music = state.music != null,
                muted = muted,
                onClose = onClose,
                onPlayPause = { playing = !playing },
                onPrevious = previous,
                onNext = next,
                onMute = { muted = !muted },
                cast = cast,
            )
        }
    }
}

/** Steps on after the interval while [autoStep]; hides the controls a while after they showed. */
@Composable
private fun Timers(
    slide: Int,
    autoStep: Boolean,
    hideControls: Boolean,
    onStep: () -> Unit,
    onHideControls: () -> Unit,
) {
    LaunchedEffect(slide, autoStep) {
        if (!autoStep) return@LaunchedEffect
        delay(MemorySlideshow.INTERVAL_MS)
        onStep()
    }
    LaunchedEffect(hideControls) {
        if (!hideControls) return@LaunchedEffect
        delay(MemorySlideshow.CONTROLS_HIDE_MS)
        onHideControls()
    }
}

/** The title card ([item] null) and photos are shown for the interval; videos until they end, unless they failed. */
private fun isTimed(item: MediaItem?, stills: Set<Long>): Boolean =
    item == null || item.kind != MediaKind.VIDEO || item.fileId in stills

/** How slides are drawn. */
private class SlideLook(val image: ViewerImage, val video: SlideshowVideo, val reducedMotion: Boolean)

/** Whether videos play and make a sound, and which ones could not be played. */
private class VideoState(val playing: Boolean, val muted: Boolean, val stills: Set<Long>)

/** The title card (slide 0) and the photos, cross-faded. */
@Composable
private fun Slides(
    memory: Memory,
    items: List<MediaItem>,
    slide: Int,
    look: SlideLook,
    video: VideoState,
    onVideoEnded: (index: Int) -> Unit,
    onVideoFailed: (fileId: Long) -> Unit,
) {
    val crossfade = MemorySlideshow.crossfadeMs(look.reducedMotion)
    AnimatedContent(
        targetState = slide,
        transitionSpec = { fadeIn(tween(crossfade)) togetherWith fadeOut(tween(crossfade)) },
        label = "slide",
        modifier = Modifier.fillMaxSize(),
    ) { index ->
        val item = items.getOrNull(index - 1)
        when {
            index == 0 || item == null -> TitleCard(memory, items, look.image, look.reducedMotion)

            item.kind == MediaKind.VIDEO && item.fileId !in video.stills -> Box(Modifier.fillMaxSize()) {
                look.video.Content(
                    item = item,
                    playing = video.playing && index == slide,
                    muted = video.muted,
                    onEnded = { onVideoEnded(index) },
                    onError = { onVideoFailed(item.fileId) },
                )
                SlideDescription(item, index, items.size)
            }

            else -> Photo(item, index, items.size, look.image, look.reducedMotion)
        }
    }
}

/** The title card first: the memory's title and dates over its cover, darkened. */
@Composable
private fun TitleCard(memory: Memory, items: List<MediaItem>, image: ViewerImage, reducedMotion: Boolean) {
    val title = memoryTitle(memory)
    val dates = memoryDateLine(memory)
    val cover = items.firstOrNull { it.fileId == memory.cover } ?: items.firstOrNull()
    Box(Modifier.fillMaxSize().semantics { contentDescription = listOfNotNull(title, dates).joinToString() }) {
        if (cover != null) Drifting(reducedMotion) { image.Content(cover, false, null, it) }
        Box(Modifier.fillMaxSize().background(TITLE_SHADE))
        Column(
            Modifier.align(Alignment.Center).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                color = Color.White,
                style = MaterialTheme.typography.displaySmall,
                fontFamily = FontFamily.Serif,
                textAlign = TextAlign.Center,
            )
            if (dates != null) {
                Text(
                    dates,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun Photo(item: MediaItem, index: Int, total: Int, image: ViewerImage, reducedMotion: Boolean) {
    Box(Modifier.fillMaxSize()) {
        Drifting(reducedMotion) { image.Content(item, false, null, it) }
        SlideDescription(item, index, total)
    }
}

/** "Photo 3 of 12" for TalkBack, read when the slide changes. */
@Composable
private fun SlideDescription(item: MediaItem, index: Int, total: Int) {
    val text = stringResource(
        if (item.kind == MediaKind.VIDEO) R.string.slideshow_video_of else R.string.slideshow_photo_of,
        index,
        total,
    )
    Box(
        Modifier.fillMaxSize().semantics {
            contentDescription = text
            liveRegion = LiveRegionMode.Polite
        },
    )
}

/** The slow zoom of a slide while it is shown (Ken Burns); none with reduced motion. */
@Composable
private fun Drifting(reducedMotion: Boolean, content: @Composable (Modifier) -> Unit) {
    val target = MemorySlideshow.driftScale(reducedMotion)
    val scale = remember { Animatable(1f) }
    LaunchedEffect(target) {
        scale.animateTo(target, tween(MemorySlideshow.DRIFT_MS.toInt(), easing = LinearEasing))
    }
    content(
        Modifier.fillMaxSize().graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        },
    )
}

@Composable
private fun Controls(
    title: String,
    playing: Boolean,
    music: Boolean,
    muted: Boolean,
    onClose: () -> Unit,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onMute: () -> Unit,
    cast: CastControl,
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
            IconButton(onClick = onClose, colors = colors) {
                Icon(Icons.Default.Close, stringResource(R.string.slideshow_close))
            }
            Text(
                title,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            CastButton(cast.state, onClick = cast.onPick, colors = colors)
            if (music) {
                IconButton(onClick = onMute, colors = colors) {
                    Icon(
                        if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        stringResource(if (muted) R.string.slideshow_music_on else R.string.slideshow_music_off),
                    )
                }
            }
        }
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, CONTROL_SHADE)))
                .safeDrawingPadding()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onPrevious, colors = colors) {
                Icon(Icons.Default.SkipPrevious, stringResource(R.string.slideshow_previous))
            }
            IconButton(onClick = onPlayPause, colors = colors, modifier = Modifier.size(PLAY_SIZE)) {
                Icon(
                    if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    stringResource(if (playing) R.string.slideshow_pause else R.string.slideshow_play),
                    modifier = Modifier.size(PLAY_ICON),
                )
            }
            IconButton(onClick = onNext, colors = colors) {
                Icon(Icons.Default.SkipNext, stringResource(R.string.slideshow_next))
            }
        }
    }
}

/** ← → step, Space plays or pauses, Escape closes (SPEC §6.6). */
@Composable
private fun SlideshowKeys(onPrevious: () -> Unit, onNext: () -> Unit, onPlayPause: () -> Unit, onClose: () -> Unit) {
    val resources = LocalResources.current
    val title = stringResource(R.string.slideshow_keys_title)
    val group = remember(title, resources) {
        SLIDESHOW_KEYS.group(title) { key ->
            resources.getString(
                when (key) {
                    SlideshowKey.PREVIOUS -> R.string.slideshow_previous
                    SlideshowKey.NEXT -> R.string.slideshow_next
                    SlideshowKey.PLAY_PAUSE -> R.string.slideshow_play_pause
                    SlideshowKey.CLOSE -> R.string.slideshow_close
                },
            )
        }
    }
    KeyShortcuts(group) { press ->
        when (SLIDESHOW_KEYS.command(press)) {
            SlideshowKey.PREVIOUS -> onPrevious()
            SlideshowKey.NEXT -> onNext()
            SlideshowKey.PLAY_PAUSE -> onPlayPause()
            SlideshowKey.CLOSE -> onClose()
            null -> return@KeyShortcuts false
        }
        true
    }
}

private enum class SlideshowKey { PREVIOUS, NEXT, PLAY_PAUSE, CLOSE }

private val SLIDESHOW_KEYS = KeyMap(
    listOf(
        KeyBinding(SlideshowKey.PREVIOUS, KeyEvent.KEYCODE_DPAD_LEFT),
        KeyBinding(SlideshowKey.NEXT, KeyEvent.KEYCODE_DPAD_RIGHT),
        KeyBinding(SlideshowKey.PLAY_PAUSE, KeyEvent.KEYCODE_SPACE),
        KeyBinding(SlideshowKey.CLOSE, KeyEvent.KEYCODE_ESCAPE),
    ),
)

/** The screen stays on while a slideshow shows. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

private fun touchExploration(context: Context): Boolean =
    (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)?.isTouchExplorationEnabled ==
        true

private val TITLE_SHADE = Color.Black.copy(alpha = 0.45f)
private val CONTROL_SHADE = Color.Black.copy(alpha = 0.55f)
private val PLAY_SIZE = 64.dp
private val PLAY_ICON = 40.dp
const val SLIDESHOW_TAG = "memorySlideshow"
