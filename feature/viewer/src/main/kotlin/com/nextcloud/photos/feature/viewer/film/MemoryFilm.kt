/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.domain.films.FilmContent
import com.nextcloud.photos.core.domain.films.FilmLayer
import com.nextcloud.photos.core.domain.films.FilmPlan
import com.nextcloud.photos.core.domain.films.FilmShot
import com.nextcloud.photos.core.domain.films.FilmShotKind
import com.nextcloud.photos.core.domain.films.look
import com.nextcloud.photos.core.domain.memories.MemorySlideshow
import com.nextcloud.photos.core.model.FilmChoice
import com.nextcloud.photos.core.model.FilmSoundtrack
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.ui.memories.memoryDateLine
import com.nextcloud.photos.core.ui.memories.memoryTitle
import com.nextcloud.photos.core.ui.rememberReducedMotion
import com.nextcloud.photos.feature.viewer.LiveMotion
import com.nextcloud.photos.feature.viewer.R
import com.nextcloud.photos.feature.viewer.VideoPlayer
import com.nextcloud.photos.feature.viewer.slideshow.SlideshowVideo
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/** The memory film (SPEC §8) over the screen it was started from; it closes when the memory is gone. */
@Composable
fun MemoryFilmRoute(
    memoryId: String,
    pictures: FilmPictures,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    exportOnOpen: Boolean = false,
    viewModel: FilmViewModel = hiltViewModel<FilmViewModel, FilmViewModel.Factory>(key = "film-$memoryId") {
        it.create(memoryId)
    },
    exportViewModel: FilmExportViewModel = hiltViewModel(key = "film-export-$memoryId"),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.loaded && state.memory == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    // The clips in the style's colours (as iOS); a new style plays them graded anew.
    val effects = remember(state.choice.style) { filmVideoEffects(state.choice.style.look) }
    val video = remember(viewModel, effects) {
        SlideshowVideo { item, playing, muted, onEnded, onError ->
            val client by produceState<OkHttpClient?>(null) { value = viewModel.httpClient() }
            val url by produceState<String?>(null, item.fileId) { value = viewModel.davUrl(item) }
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
                    effects = effects,
                )
            }
        }
    }
    val motion = remember(viewModel, effects) {
        FilmMotion { item, playing, onError ->
            val client by produceState<OkHttpClient?>(null) { value = viewModel.httpClient() }
            val source by produceState<LiveMotion?>(null, item.fileId) { value = viewModel.motion(item) }
            val http = client
            val live = source
            if (http != null && live != null) {
                VideoPlayer(
                    url = live.url,
                    client = http,
                    playing = playing,
                    controls = false,
                    muted = true,
                    clip = live.clip,
                    modifier = Modifier.fillMaxSize(),
                    onError = onError,
                    effects = effects,
                    fill = true,
                )
            }
        }
    }
    val exportState by exportViewModel.state.collectAsStateWithLifecycle()
    // "Export video…" of the memory's menu: the export starts at once, and closing it closes the film too.
    var exportShown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(exportState) {
        if (!exportOnOpen) return@LaunchedEffect
        if (exportState != FilmExportState.Idle) {
            exportShown = true
        } else if (exportShown) {
            onClose()
        }
    }
    MemoryFilm(
        state = state,
        pictures = pictures,
        onClose = onClose,
        onChoose = viewModel::choose,
        modifier = modifier,
        video = video,
        musicPlayer = FilmMusicPlayer { file, playing, time, volume -> FilmMusicPlayback(file, playing, time, volume) },
        onExport = { texts -> exportViewModel.start(state, pictures, texts) },
        exporting = exportState != FilmExportState.Idle,
        initialPlaying = if (exportOnOpen) false else null,
        exportOnOpen = exportOnOpen,
        motion = motion,
    )
    val context = LocalContext.current
    val share = stringResource(R.string.film_export_share)
    FilmExportDialog(
        state = exportState,
        details = exportDetails(state),
        onShare = {
            (exportState as? FilmExportState.Done)?.let { done ->
                val send = Intent(Intent.ACTION_SEND)
                    .setType(VIDEO_MP4)
                    .putExtra(Intent.EXTRA_STREAM, exportViewModel.shareUri(done.file))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(Intent.createChooser(send, share))
            }
        },
        onSave = exportViewModel::save,
        onClose = exportViewModel::close,
        onSaveToNextcloud = exportViewModel::saveToNextcloud,
    )
}

/** "1080p · Super 8 · Super 8 music": what the video is made of (as iOS, the export says which style and music). */
@Composable
private fun exportDetails(state: FilmUiState): String {
    val style = styleTitle(state.choice.style)
    val music = when {
        state.music == null -> stringResource(R.string.film_no_music)
        state.choice.soundtrack == FilmSoundtrack.MINE -> state.ownMusic?.title.orEmpty()
        else -> stringResource(R.string.film_style_music, style)
    }
    return stringResource(R.string.film_export_details, style, music)
}

/**
 * A memory as a film (SPEC §8, as iOS `MemoryFilmPlayer`, §15.1 MF-1 and §16.6 FS-2): the plan's title card,
 * pictures with their camera moves, clips and map flights, cut to the music's beat, in the chosen style's look; the
 * music follows the film's clock. A tap shows or hides the controls (they hide after 3.5 s while playing): close,
 * mute, the style and music menu, previous/play-pause/next and a scrubber with the elapsed and total time; at the end
 * "Play again". Keys ← → (segments), Space, M (mute), Escape. With TalkBack the film starts paused and each segment is
 * described; with reduced motion the camera stays still and the map does not fly. It pauses in the background and
 * keeps the screen on.
 */
@Composable
@Suppress("LongParameterList", "CyclomaticComplexMethod") // the film's state lives here
fun MemoryFilm(
    state: FilmUiState,
    pictures: FilmPictures,
    onClose: () -> Unit,
    onChoose: (FilmChoice, Long?) -> Unit,
    modifier: Modifier = Modifier,
    video: SlideshowVideo = SlideshowVideo.None,
    musicPlayer: FilmMusicPlayer = FilmMusicPlayer.None,
    initialTime: Double = 0.0,
    initialControls: Boolean = true,
    initialPlaying: Boolean? = null,
    /** Where the pictures are prepared (blur, faces); the main thread in tests, so they are ready when idle. */
    preparing: CoroutineDispatcher = Dispatchers.Default,
    onExport: ((FilmTexts) -> Unit)? = null,
    exporting: Boolean = false,
    motion: FilmMotion = FilmMotion.None,
    /** Start [onExport] as soon as the film is planned ("Export video…" of the memory's menu), once. */
    exportOnOpen: Boolean = false,
) {
    val plan = state.plan
    val context = LocalContext.current
    val screenReader = remember(context) { touchExploration(context) }
    val reducedMotion = rememberReducedMotion()
    var time by rememberSaveable { mutableDoubleStateOf(initialTime) }
    var playing by rememberSaveable { mutableStateOf(initialPlaying ?: MemorySlideshow.startsPlaying(screenReader)) }
    var controls by remember { mutableStateOf(initialControls) }
    var muted by rememberSaveable { mutableStateOf(false) }
    var failedClips by remember { mutableStateOf(emptySet<Long>()) }
    val duration = plan?.duration ?: 0.0
    val ended = plan != null && time >= duration

    // After a change of style the film goes on from the picture it was at.
    LaunchedEffect(plan) {
        val resume = state.resumeAt ?: return@LaunchedEffect
        val index = plan?.shots?.indexOfFirst { it.fileId == resume } ?: return@LaunchedEffect
        plan.segments.firstOrNull { (it.content as? FilmContent.Shot)?.index == index }?.let { time = it.start }
    }
    FilmClock(plan, playing, { time }, onTick = { time = minOf(duration, time + it) }, onEnd = { playing = false })
    KeepScreenOn()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { playing = false }
    // The film waits while its video is made.
    LaunchedEffect(exporting) { if (exporting) playing = false }
    LaunchedEffect(controls, playing) {
        if (controls && playing) {
            kotlinx.coroutines.delay(MemorySlideshow.CONTROLS_HIDE_MS)
            controls = false
        }
    }
    val texts = filmTexts(state)
    val actions = FilmActions(
        onPlayPause = {
            if (ended) time = 0.0
            playing = !playing || ended
        },
        onPrevious = { plan?.let { time = it.previousStart(time) } },
        onNext = { plan?.let { p -> time = p.nextStart(time) ?: p.duration } },
        onMute = { muted = !muted },
        onClose = onClose,
        onSeek = { time = it.coerceIn(0.0, duration) },
        onReplay = {
            time = 0.0
            playing = true
        },
        onChoose = { choice -> onChoose(choice, plan?.let { currentShot(it, time) }?.let { plan.shots[it].fileId }) },
        onExport = onExport?.let { export -> { export(texts) } },
    )
    var exportStarted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(plan, exportOnOpen) {
        if (exportOnOpen && plan != null && !exportStarted) {
            exportStarted = true
            onExport?.invoke(texts)
        }
    }
    FilmKeys(actions)
    val music = state.music
    if (plan != null && music != null) {
        musicPlayer.Content(music, playing && !muted && !ended, { time }) {
            (minOf(1.0, time / MUSIC_FADE_IN) * plan.brightness(time).coerceAtLeast(0.0)).toFloat()
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                controls = !controls
            }
            .testTag(FILM_TAG),
    ) {
        if (plan == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        } else {
            FilmFrame(
                state = state,
                plan = plan,
                time = { time },
                pictures = pictures,
                texts = texts,
                still = reducedMotion,
                preparing = preparing,
                clips = ClipState(video, playing, muted || music != null, failedClips, motion) {
                    failedClips = failedClips + it
                },
            )
            SegmentDescription(plan, state.items, texts, time)
        }
        if (controls || ended) {
            FilmControls(
                title = state.memory?.let { memoryTitle(it) }.orEmpty(),
                time = time,
                duration = duration,
                playing = playing && !ended,
                ended = ended,
                hasSound = music != null,
                muted = muted,
                choice = state.choice,
                ownMusic = state.ownMusic?.title,
                actions = actions,
            )
        }
    }
}

/** The film's clock: while [playing] it advances with the display's frames and stops at the end. */
@Composable
internal fun FilmClock(
    plan: FilmPlan?,
    playing: Boolean,
    time: () -> Double,
    onTick: (Double) -> Unit,
    onEnd: () -> Unit,
) {
    LaunchedEffect(plan, playing) {
        if (plan == null || !playing) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            onTick((now - last) / NANOS)
            last = now
            if (time() >= plan.duration) {
                onEnd()
                break
            }
        }
    }
}

/** The clips' player, whether they play and sound, and which could not be played (they show their still). */
private class ClipState(
    val video: SlideshowVideo,
    val playing: Boolean,
    val silent: Boolean,
    val failed: Set<Long>,
    val motion: FilmMotion,
    val onFailed: (Long) -> Unit,
)

/** The film's picture: the layers on screen at the time, the look over them. */
@Composable
@Suppress("LongParameterList")
private fun FilmFrame(
    state: FilmUiState,
    plan: FilmPlan,
    time: () -> Double,
    pictures: FilmPictures,
    texts: FilmTexts,
    still: Boolean,
    preparing: CoroutineDispatcher,
    clips: ClipState,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val width = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val height = with(density) { maxHeight.roundToPx() }.coerceAtLeast(1)
        val renderer = remember(width, height, plan.style, still) { FilmRenderer(width, height, plan.style, still) }
        val loaded = rememberFilmPictures(plan, state.items, pictures, time(), preparing)
        val layers = plan.layers(time())
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val (x, y) = renderer.gate(time())
                translationX = x
                translationY = y
                scaleX = renderer.look.overscan.toFloat()
                scaleY = renderer.look.overscan.toFloat()
            },
        ) {
            for (layer in layers) {
                key(layer.segment) { Layer(plan, layer.segment, time, renderer, loaded, texts, state.items, clips) }
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val now = time()
            drawIntoCanvas { renderer.drawOverlay(it.nativeCanvas, now, plan.brightness(now)) }
        }
    }
}

/** One segment of the film, drawn while it is on screen (its opacity and move follow the clock). */
@Composable
@Suppress("LongParameterList")
private fun Layer(
    plan: FilmPlan,
    index: Int,
    time: () -> Double,
    renderer: FilmRenderer,
    pictures: Map<Int, FilmPicture>,
    texts: FilmTexts,
    items: List<MediaItem>,
    clips: ClipState,
) {
    val segment = plan.segments[index]
    fun layer(): FilmLayer? = plan.layers(time()).firstOrNull { it.segment == index }
    val content = segment.content
    val item = (content as? FilmContent.Shot)?.let { items.getOrNull(it.index) }
    Canvas(Modifier.fillMaxSize()) {
        val layer = layer() ?: return@Canvas
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            when (content) {
                FilmContent.Title ->
                    renderer.drawTitle(native, plan.cover?.let(pictures::get), texts, layer.progress, layer.opacity)

                is FilmContent.Shot -> pictures[content.index]?.let {
                    renderer.drawPicture(native, it, segment.seed, layer.progress, layer.opacity)
                }

                is FilmContent.Flight -> renderer.drawFlight(native, content, texts, layer.progress, layer.opacity)

                is FilmContent.Card -> Unit
            }
        }
    }
    val shot = (content as? FilmContent.Shot)?.let { plan.shots[it.index] }
    if (item != null && shot != null && item.fileId !in clips.failed) LayerClip(shot, item, index, ::layer, clips)
}

/** A layer's clip over its picture: a video, or a Live Photo's motion for its length (muted, as iOS). */
@Composable
private fun LayerClip(shot: FilmShot, item: MediaItem, index: Int, layer: () -> FilmLayer?, clips: ClipState) {
    val motion = (shot.kind as? FilmShotKind.LivePhoto)?.motion
    val moving by remember(index, motion) { derivedStateOf { motion != null && (layer()?.elapsed ?: 0.0) < motion } }
    if (!moving && !shot.isVideo) return
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = (layer()?.opacity ?: 0.0).toFloat() }) {
        if (shot.isVideo) {
            clips.video.Content(
                item = item,
                playing = clips.playing,
                muted = clips.silent,
                onEnded = {},
                onError = { clips.onFailed(item.fileId) },
            )
        } else {
            // Then the still goes on with its move.
            clips.motion.Content(item = item, playing = clips.playing, onError = { clips.onFailed(item.fileId) })
        }
    }
}

/**
 * The pictures around the time, loaded ahead (the next ~8 s) and let go once behind: a film of 60 photos never holds
 * them all.
 */
@Composable
private fun rememberFilmPictures(
    plan: FilmPlan,
    items: List<MediaItem>,
    pictures: FilmPictures,
    time: Double,
    preparing: CoroutineDispatcher,
): Map<Int, FilmPicture> {
    val loaded = remember(plan) { mutableStateMapOf<Int, FilmPicture>() }
    val wanted = plan.upcomingShots(time, LOAD_AHEAD).toSet()
    LaunchedEffect(plan, wanted) {
        loaded.keys.filter { it !in wanted }.forEach { loaded.remove(it) }
        for (index in wanted.filter { it !in loaded }) {
            val bitmap = items.getOrNull(index)?.let { pictures.load(it, PICTURE_PIXELS) } ?: continue
            loaded[index] = withContext(preparing) { FilmPicture.of(bitmap) }
        }
    }
    return loaded
}

/** The title card's words, the flights' captions. */
@Composable
private fun filmTexts(state: FilmUiState): FilmTexts {
    val memory = state.memory
    val title = memory?.let { memoryTitle(it) }.orEmpty()
    val subtitle = memory?.let { memoryDateLine(it) }
    val resources = LocalContext.current.resources
    return remember(title, subtitle, resources) {
        FilmTexts(title, subtitle) { from, to ->
            if (from != null && to != null && from != to) resources.getString(R.string.film_flight, from, to) else to
        }
    }
}

/** What is on screen, for TalkBack: read when the segment changes. */
@Composable
private fun SegmentDescription(plan: FilmPlan, items: List<MediaItem>, texts: FilmTexts, time: Double) {
    val index = plan.segmentIndex(time) ?: return
    val content = plan.segments[index].content
    val shot = (content as? FilmContent.Shot)?.let { plan.shots[it.index] }
    val text = when {
        content == FilmContent.Title -> listOfNotNull(texts.title, texts.subtitle).joinToString()

        content is FilmContent.Flight -> texts.flight(content.fromName, content.toName).orEmpty()

        shot != null -> listOfNotNull(
            stringResource(if (shot.isVideo) R.string.film_video else R.string.film_photo),
            java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).format(shot.day),
            items.getOrNull((content as FilmContent.Shot).index)?.place,
        ).joinToString()

        else -> ""
    }
    Box(
        Modifier.fillMaxSize().semantics {
            contentDescription = text
            liveRegion = LiveRegionMode.Polite
        },
    )
}

/** The picture shown at [time] (the cover during the title). */
private fun currentShot(plan: FilmPlan, time: Double): Int? =
    plan.segmentIndex(time)?.let { plan.shotIndex(plan.segments[it]) }

/** The screen stays on while a film shows. */
@Composable
internal fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

internal fun touchExploration(context: Context): Boolean =
    (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)?.isTouchExplorationEnabled ==
        true

private const val NANOS = 1e9
private const val VIDEO_MP4 = "video/mp4"
private const val MUSIC_FADE_IN = 2.0
private const val LOAD_AHEAD = 8.0

/** The long edge of the pictures the player loads: sharp on phones and tablets. */
private const val PICTURE_PIXELS = 1600
const val FILM_TAG = "memoryFilm"
