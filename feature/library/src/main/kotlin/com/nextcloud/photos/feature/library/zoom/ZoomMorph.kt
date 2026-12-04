/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.zoom

import android.widget.ImageView
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.nextcloud.photos.core.domain.zoom.LibraryZoomMorph
import com.nextcloud.photos.core.domain.zoom.MorphRect
import com.nextcloud.photos.core.domain.zoom.ZoomFlight
import com.nextcloud.photos.core.domain.zoom.ZoomMorphStyle
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import com.nextcloud.photos.feature.library.grid.TimelineGridController
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * Where the photos of the card levels are (SPEC §6.4, the zoom morph): every photo on screen reports its layout once
 * it is placed, and the frames are read only when a level change starts. Nothing is done per item of the library.
 * Main thread only.
 */
internal class ZoomPhotoFrames {
    private class Placed(val entry: TimelineEntry, val coordinates: LayoutCoordinates)

    private val placed = mutableMapOf<LibraryZoomLevel, MutableMap<Long, Placed>>()

    fun place(level: LibraryZoomLevel, entry: TimelineEntry, coordinates: LayoutCoordinates) {
        placed.getOrPut(level) { mutableMapOf() }[entry.fileId] = Placed(entry, coordinates)
    }

    fun remove(level: LibraryZoomLevel, fileId: Long) {
        placed[level]?.remove(fileId)
    }

    /** The photos of [level] on screen, as the user sees them now (a pinch's scale included), in [space]. */
    fun frames(level: LibraryZoomLevel, space: LayoutCoordinates): Map<Long, Pair<TimelineEntry, MorphRect>> {
        if (!space.isAttached) return emptyMap()
        return placed[level].orEmpty().mapNotNull { (id, photo) ->
            if (!photo.coordinates.isAttached) return@mapNotNull null
            id to (photo.entry to space.localBoundingBoxOf(photo.coordinates, clipBounds = false).toMorphRect())
        }.toMap()
    }
}

/** What a level change starts from, recorded when it is asked for (before the old level moves or goes). */
internal data class MorphStart(
    val from: LibraryZoomLevel,
    val to: LibraryZoomLevel,
    val zoomedIn: Boolean,
    /** Where the zoom started (the fingers), in the zoom content; null: the hero, or the middle of the screen. */
    val anchor: Offset?,
    /** The photos of [from] on screen (none when it is the grid: its tiles stay put and are read at the launch). */
    val source: Map<Long, Pair<TimelineEntry, MorphRect>>,
    /** The photo of the card or tile the zoom starts from… */
    val heroSource: TimelineEntry?,
    /** …and of the card or tile it arrives at. */
    val heroDestination: TimelineEntry?,
    /** Into the grid: the scroll request that puts the photo in place. */
    val gridScroll: Long? = null,
)

/** A photo on its way, with what it shows and its corners in dp at both ends. */
internal data class ShownFlight(
    val flight: ZoomFlight,
    val source: TimelineEntry,
    val destination: TimelineEntry,
    val fromCornerDp: Float,
    val toCornerDp: Float,
)

/**
 * The morph between the zoom levels (SPEC §6.4, as iOS §17.5): the photos on screen on both levels travel from their
 * place on the old level to their place on the new one, while the rest of the levels cross-fade with a slight scale
 * around the fingers. With animations off it is a plain cross-fade.
 */
@Stable
internal class ZoomMorph {
    val photos = ZoomPhotoFrames()

    /** The zoom content's coordinates, which the frames are measured in. */
    var space: LayoutCoordinates? = null

    /** The level change asked for and not yet started. */
    var start: MorphStart? = null

    /** The level shown before the change under way (the one that fades out); the level itself when none is. */
    var settled by mutableStateOf<LibraryZoomLevel?>(null)

    /** The level the last change went to. */
    private var target: LibraryZoomLevel? = null

    var style by mutableStateOf(ZoomMorphStyle.FLIGHTS)
        private set
    var zoomedIn by mutableStateOf(true)
        private set
    var anchor by mutableStateOf<Offset?>(null)
        private set

    /** Time into the change under way; the levels and the photos derive their progress from it. */
    var elapsedMs by mutableFloatStateOf(0f)

    var flights by mutableStateOf<List<ShownFlight>>(emptyList())
        private set

    /** Photos whose travelling copy stands in for them: hidden on both levels until it lands. */
    var hidden by mutableStateOf<Set<Long>>(emptySet())
        private set

    /** Grid tiles the photos fly out of or into, painted over in the background colour meanwhile. */
    var holes by mutableStateOf<List<MorphRect>>(emptyList())
        private set

    /** A card level that has scrolled to where it opens. */
    var readyLevel: LibraryZoomLevel? = null

    private var runs = 0

    /** How far the levels' cross-fade is (eased, 0…1). */
    val levelProgress: Float
        get() = FastOutSlowInEasing.transform(LibraryZoomMorph.levelFraction(elapsedMs, style))

    /** How far the photos are on their way (eased, 0…1). */
    val flightProgress: Float
        get() = FastOutSlowInEasing.transform(LibraryZoomMorph.flightFraction(elapsedMs))

    /**
     * The level shown is now [level]: plays the change from the level shown before, or just remembers it the first
     * time. Suspends until the change is over; cancelled by the next one.
     */
    suspend fun show(level: LibraryZoomLevel, reducedMotion: Boolean, grid: TimelineGridController) {
        val from = target ?: settled
        target = level
        if (from == null || from == level) {
            settled = level
            return
        }
        settled = from
        val run = ++runs
        val start = start?.takeIf { it.from == from && it.to == level }
        this.start = null
        style = LibraryZoomMorph.style(reducedMotion)
        zoomedIn = start?.zoomedIn ?: (level.ordinal > from.ordinal)
        anchor = start?.anchor
        elapsedMs = 0f
        try {
            if (style == ZoomMorphStyle.FLIGHTS && start != null) {
                awaitLaidOut(start, grid)
                launch(start, grid)
            }
            val duration = LibraryZoomMorph.durationMs(style).toInt()
            animate(0f, duration.toFloat(), animationSpec = tween(duration, easing = LinearEasing)) { value, _ ->
                elapsedMs = value
            }
            settled = level
        } finally {
            if (run == runs) {
                flights = emptyList()
                hidden = emptySet()
                holes = emptyList()
                elapsedMs = 0f
            }
        }
    }

    /** The new level is laid out a frame or two later, the grid once it has scrolled to its photo. */
    private suspend fun awaitLaidOut(start: MorphStart, grid: TimelineGridController) {
        withTimeoutOrNull(SETTLE_TIMEOUT_MS) {
            while (true) {
                val ready = if (start.to == LibraryZoomLevel.ALL) {
                    start.gridScroll == null || grid.scrolled(start.gridScroll)
                } else {
                    readyLevel == start.to
                }
                if (ready) break
                withFrameNanos { }
            }
        }
        repeat(SETTLE_FRAMES) { withFrameNanos { } }
    }

    /** Sends the photos on screen on both levels on their way. */
    private fun launch(start: MorphStart, grid: TimelineGridController) {
        val space = space?.takeIf { it.isAttached } ?: return
        val (entries, source, destination) = endpoints(start, grid, space)
        val size = space.size
        val viewport = MorphRect(0f, 0f, size.width.toFloat(), size.height.toFloat())
        val hero = start.heroSource?.fileId?.let { first -> start.heroDestination?.fileId?.let { first to it } }
        val anchor = start.anchor
            ?: start.heroSource?.let { source[it.fileId] }?.let { Offset(it.centerX, it.centerY) }
            ?: Offset(viewport.centerX, viewport.centerY)
        this.anchor = anchor
        val plan = LibraryZoomMorph.flights(source, destination, hero, viewport, anchor.x, anchor.y)
        val fromCorner = LibraryZoomMorph.cornerRadiusDp(start.from)
        val toCorner = LibraryZoomMorph.cornerRadiusDp(start.to)
        val shown = plan.mapNotNull { flight ->
            val from = entries[flight.source] ?: return@mapNotNull null
            val to = entries[flight.destination] ?: return@mapNotNull null
            ShownFlight(flight, from, to, fromCorner, toCorner)
        }
        if (shown.isEmpty()) return
        holes = when (LibraryZoomLevel.ALL) {
            start.from -> shown.map { it.flight.from }
            start.to -> shown.map { it.flight.to }
            else -> emptyList()
        }
        hidden = shown.flatMap { listOf(it.flight.source, it.flight.destination) }.toSet()
        flights = shown
    }

    /** The photos a change can show, and where they are on the old level and on the new one. */
    private data class Endpoints(
        val entries: Map<Long, TimelineEntry>,
        val source: Map<Long, MorphRect>,
        val destination: Map<Long, MorphRect>,
    )

    private fun endpoints(start: MorphStart, grid: TimelineGridController, space: LayoutCoordinates): Endpoints {
        val entries = HashMap<Long, TimelineEntry>()
        listOfNotNull(start.heroSource, start.heroDestination).forEach { entries[it.fileId] = it }
        val cards = { placed: Map<Long, Pair<TimelineEntry, MorphRect>> ->
            placed.mapValues { (id, photo) -> photo.second.also { entries[id] = photo.first } }
        }
        var source = cards(start.source)
        val destination = if (start.to == LibraryZoomLevel.ALL) {
            // Into the grid: the cards' photos (and the hero) where their tiles are now.
            val ids = source.keys + listOfNotNull(start.heroDestination?.fileId)
            gridTiles(grid, space).filterKeys { it in ids }
        } else {
            cards(photos.frames(start.to, space))
        }
        if (start.from == LibraryZoomLevel.ALL) {
            // Out of the grid: the tiles of the photos the new level shows.
            val ids = destination.keys + listOfNotNull(start.heroSource?.fileId)
            source = gridTiles(grid, space).filterKeys { it in ids }
        }
        return Endpoints(entries, source, destination)
    }

    private fun gridTiles(grid: TimelineGridController, space: LayoutCoordinates): Map<Long, MorphRect> =
        grid.visibleTiles().mapValues { (_, bounds) ->
            Rect(space.windowToLocal(bounds.topLeft), space.windowToLocal(bounds.bottomRight)).toMorphRect()
        }

    private companion object {
        /** The longest a change waits for the new level to be laid out before its photos travel anyway. */
        const val SETTLE_TIMEOUT_MS = 300L

        /** Frames after that, for the layout to be drawn where it was placed. */
        const val SETTLE_FRAMES = 2
    }
}

private fun Rect.toMorphRect() = MorphRect(left, top, right, bottom)

/** The photos of one card level and the morph: what the cards' photos report to and are hidden by. */
internal class LevelPhotos(val level: LibraryZoomLevel, val morph: ZoomMorph)

/** The level the photos below belong to; none in previews of single cards. */
internal val LocalLevelPhotos = staticCompositionLocalOf<LevelPhotos?> { null }

/** A photo of a card: reports where it is, and is hidden while its travelling copy stands in for it. */
@Composable
internal fun Modifier.zoomPhoto(entry: TimelineEntry): Modifier {
    val photos = LocalLevelPhotos.current ?: return this
    val frames = photos.morph.photos
    DisposableEffect(photos, entry.fileId) {
        onDispose { frames.remove(photos.level, entry.fileId) }
    }
    return onPlaced { frames.place(photos.level, entry, it) }
        .graphicsLayer { alpha = if (entry.fileId in photos.morph.hidden) 0f else 1f }
}

/** Writing on a photo (a card's date, "+N"): hidden while the photo travels, and fading in when it lands. */
@Composable
internal fun Modifier.zoomCaption(fileId: Long): Modifier {
    val photos = LocalLevelPhotos.current ?: return this
    val travelling = fileId in photos.morph.hidden
    val alpha by animateFloatAsState(
        targetValue = if (travelling) 0f else 1f,
        animationSpec = tween(if (travelling) 0 else CAPTION_FADE_MS),
        label = "caption",
    )
    return graphicsLayer { this.alpha = alpha }
}

/**
 * A level during a change: the one that is left fades out and grows (zooming in) or shrinks away, the new one fades
 * in from the other side; around the fingers. Only fades with animations off.
 */
internal fun Modifier.morphLevel(morph: ZoomMorph, incoming: Boolean, changing: Boolean): Modifier = if (!changing) {
    this
} else {
    graphicsLayer {
        val progress = morph.levelProgress
        alpha = if (incoming) progress else 1f - progress
        if (morph.style == ZoomMorphStyle.FLIGHTS) {
            val scale = LibraryZoomMorph.levelScale(progress, morph.zoomedIn, incoming)
            scaleX = scale
            scaleY = scale
            val anchor = morph.anchor
            if (anchor != null && size.width > 0 && size.height > 0) {
                transformOrigin = TransformOrigin(anchor.x / size.width, anchor.y / size.height)
            }
        }
    }
}

/** The grid tiles the photos fly out of or into, in the background colour until they land. */
@Composable
internal fun ZoomGridHoles(morph: ZoomMorph, color: Color, modifier: Modifier = Modifier) {
    val holes = morph.holes
    if (holes.isEmpty()) return
    Canvas(modifier.fillMaxSize()) {
        holes.forEach { drawRect(color, Offset(it.left, it.top), Size(it.width, it.height)) }
    }
}

/** The travelling photos, above both levels, drawn by the grid's own image loading (already in memory). */
@Composable
internal fun ZoomFlights(morph: ZoomMorph, images: TileImageLoader, modifier: Modifier = Modifier) {
    val flights = morph.flights
    if (flights.isEmpty()) return
    Box(modifier.fillMaxSize()) {
        flights.forEachIndexed { index, shown -> key(index, shown.flight) { Flight(shown, morph, images) } }
    }
}

@Composable
private fun Flight(shown: ShownFlight, morph: ZoomMorph, images: TileImageLoader) {
    val flight = shown.flight
    Box(
        Modifier
            .layout { measurable, _ ->
                val frame = flight.frame(morph.flightProgress)
                val width = frame.width.roundToInt().coerceAtLeast(0)
                val height = frame.height.roundToInt().coerceAtLeast(0)
                val placeable = measurable.measure(Constraints.fixed(width, height))
                layout(width, height) { placeable.place(frame.left.roundToInt(), frame.top.roundToInt()) }
            }
            .graphicsLayer {
                val progress = morph.flightProgress
                val corner = shown.fromCornerDp + (shown.toCornerDp - shown.fromCornerDp) * progress
                shape = RoundedCornerShape(corner.dp)
                clip = true
            },
    ) {
        // The size the photo is shown at on the level it leaves: the request the cache already holds.
        FlightImage(shown.source, flight.from, images, Modifier.fillMaxSize())
        if (flight.crossFades) {
            FlightImage(
                shown.destination,
                flight.to,
                images,
                Modifier.fillMaxSize().graphicsLayer { alpha = morph.flightProgress },
            )
        }
    }
}

@Composable
private fun FlightImage(entry: TimelineEntry, frame: MorphRect, images: TileImageLoader, modifier: Modifier) {
    val sizePx = maxOf(frame.width, frame.height).roundToInt()
    AndroidView(
        factory = { context -> ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
        update = { view -> images.load(view, entry, sizePx) },
        onRelease = { view -> images.clear(view) },
        modifier = modifier,
    )
}

private const val CAPTION_FADE_MS = 200
