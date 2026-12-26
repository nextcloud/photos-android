/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.CanvasOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.google.common.collect.ImmutableList
import com.nextcloud.photos.core.domain.films.FilmContent
import com.nextcloud.photos.core.domain.films.FilmLayer
import com.nextcloud.photos.core.domain.films.FilmPlan
import com.nextcloud.photos.core.domain.films.FilmShotKind
import com.nextcloud.photos.core.logging.PhotosLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import com.nextcloud.photos.core.model.MediaItem as PhotoItem

/**
 * Renders a memory film into a video (SPEC §8, as iOS `FilmExporter`, §15.1 MF-2) with Media3 Transformer, which
 * needs no Play Services: 1920 × 1080, 30 fps, H.264, every frame drawn by the same [FilmRenderer] as the player from
 * the same plan (pictures at up to 1920 px; clips with their own frames from their originals, graded with the look),
 * the music looped and faded in and out. Without music the clips' own sound plays where they are (as iOS), else the
 * video is silent.
 */
@OptIn(UnstableApi::class)
class FilmExporter(
    private val context: Context,
    private val pictures: FilmPictures,
    private val clips: FilmClips = FilmClips.None,
) {
    /** Exports [plan] to [output]; [onProgress] gets 0…1. Cancelling the coroutine cancels the export. */
    suspend fun export(
        plan: FilmPlan,
        items: List<PhotoItem>,
        texts: FilmTexts,
        music: File?,
        output: File,
        onProgress: (Float) -> Unit,
    ) {
        val renderer = FilmRenderer(WIDTH, HEIGHT, plan.style)
        val clipFiles = clipFiles(plan, items)
        val frames = ExportFrames(plan, items, pictures, clipFiles)
        val sound = music?.let(FilmVideo::music) ?: clipSound(plan, clipFiles)
        try {
            FilmVideo.write(context, plan.duration, output, sound, onProgress) { canvas, time ->
                renderer.drawFrame(canvas, plan, time, frames.at(time), texts, frames.clipsAt(time))
            }
        } finally {
            frames.close()
        }
    }

    /**
     * The originals of the film's clips by shot index (downloaded when not on the device); those that cannot be had
     * are left out.
     */
    private suspend fun clipFiles(plan: FilmPlan, items: List<PhotoItem>): Map<Int, File> = buildMap {
        plan.shots.forEachIndexed { index, shot ->
            if (!shot.isVideo && shot.kind !is FilmShotKind.LivePhoto) return@forEachIndexed
            val item = items.getOrNull(index) ?: return@forEachIndexed
            val file = try {
                clips.file(item)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                // Offline or a server error: the clip shows as its still.
                PhotosLog.w(TAG, "A clip of the film is shown as its still", e)
                null
            }
            file?.let { put(index, it) }
        }
    }

    /**
     * The clips' own sound where they play (as iOS when the film has no music): each clip's sound from its start for
     * as long as it is on screen, silence between; null without clips.
     */
    private fun clipSound(plan: FilmPlan, files: Map<Int, File>): EditedMediaItemSequence? {
        var cursor = 0.0
        val builder = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
            .experimentalSetForceAudioTrack(true)
        var any = false
        val clips = plan.segments.mapNotNull { segment ->
            val index = (segment.content as? FilmContent.Shot)?.index
            val file = index?.let(files::get)
            val length = index?.let { (plan.shots[it].kind as? FilmShotKind.Video)?.duration }
            if (file != null && length != null) Triple(segment, file, length) else null
        }
        for ((segment, file, length) in clips) {
            val start = maxOf(cursor, segment.start)
            val play = minOf(length, segment.end - start)
            if (play <= MIN_SOUND) continue
            if (start - cursor > MIN_SOUND) builder.addGap(((start - cursor) * MICROS).toLong())
            val clipping = MediaItem.ClippingConfiguration.Builder().setEndPositionMs((play * MILLIS).toLong()).build()
            val item = MediaItem.Builder().setUri(Uri.fromFile(file)).setClippingConfiguration(clipping).build()
            builder.addItem(EditedMediaItem.Builder(item).setRemoveVideo(true).build())
            cursor = start + play
            any = true
        }
        return if (any) builder.build() else null
    }

    companion object {
        const val WIDTH = 1920
        const val HEIGHT = 1080
        const val FRAME_RATE = 30
        private const val MICROS = 1_000_000.0
        private const val MILLIS = 1_000.0
        private const val MIN_SOUND = 0.05
        private const val TAG = "FilmExporter"
    }
}

/**
 * Writes a film whose every frame is drawn on a [Canvas] into an MP4 with Media3 Transformer (no Play Services needed):
 * [FilmExporter.WIDTH] × [FilmExporter.HEIGHT], [FilmExporter.FRAME_RATE] fps, H.264 and AAC; a black still is the
 * input and an overlay paints the whole frame over it. The memory films and "Through the years" share it.
 */
@OptIn(UnstableApi::class)
internal object FilmVideo {
    private const val MICROS = 1_000_000.0
    private const val MILLIS = 1_000.0
    private const val PERCENT = 100f
    private const val PROGRESS_MS = 250L

    /** The music, looped for as long as the film runs. */
    fun music(file: File): EditedMediaItemSequence {
        val sound = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(file))).setRemoveVideo(true).build()
        return EditedMediaItemSequence.Builder(sound).setIsLooping(true).build()
    }

    /**
     * Writes [duration] seconds to [output] (its folder also gets the input still), [draw] painting the frame at each
     * time in seconds, with [sound] (faded in and out with the picture) or silent; [onProgress] gets 0…1.
     * Cancelling the coroutine cancels the export.
     */
    suspend fun write(
        context: Context,
        duration: Double,
        output: File,
        sound: EditedMediaItemSequence?,
        onProgress: (Float) -> Unit,
        draw: (Canvas, Double) -> Unit,
    ) {
        val folder = output.parentFile ?: throw IOException("No folder for $output")
        val frame = File(folder, "frame.png")
        withContext(Dispatchers.IO) { blackFrame(frame) }
        val overlay = object : CanvasOverlay(true) {
            override fun onDraw(canvas: Canvas, presentationTimeUs: Long) {
                draw(canvas, presentationTimeUs / MICROS)
            }
        }
        val width = FilmExporter.WIDTH
        val height = FilmExporter.HEIGHT
        val video = EditedMediaItem.Builder(
            MediaItem.Builder().setUri(Uri.fromFile(frame)).setImageDurationMs((duration * MILLIS).toLong()).build(),
        )
            .setFrameRate(FilmExporter.FRAME_RATE)
            .setEffects(
                Effects(
                    ImmutableList.of(),
                    ImmutableList.of<Effect>(
                        Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT),
                        OverlayEffect(ImmutableList.of<TextureOverlay>(overlay)),
                    ),
                ),
            )
            .build()
        val sequences = listOfNotNull(EditedMediaItemSequence.Builder(video).build(), sound)
        val composition = Composition.Builder(sequences)
            .setEffects(
                Effects(ImmutableList.of<AudioProcessor>(FadeAudioProcessor(duration)), ImmutableList.of()),
            )
            .build()
        withContext(Dispatchers.Main) { run(context, composition, output, onProgress) }
    }

    private suspend fun run(context: Context, composition: Composition, output: File, onProgress: (Float) -> Unit) {
        lateinit var transformer: Transformer
        kotlinx.coroutines.coroutineScope {
            val progress = launch {
                val holder = ProgressHolder()
                while (true) {
                    delay(PROGRESS_MS)
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress(holder.progress / PERCENT)
                    }
                }
            }
            try {
                suspendCancellableCoroutine { continuation ->
                    transformer = Transformer.Builder(context)
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .addListener(
                            object : Transformer.Listener {
                                override fun onCompleted(composition: Composition, result: ExportResult) {
                                    continuation.resume(Unit)
                                }

                                override fun onError(
                                    composition: Composition,
                                    result: ExportResult,
                                    exception: ExportException,
                                ) {
                                    continuation.resumeWithException(exception)
                                }
                            },
                        )
                        .build()
                    continuation.invokeOnCancellation { transformer.cancel() }
                    transformer.start(composition, output.path)
                }
            } finally {
                progress.cancel()
            }
        }
    }

    /** The input frame Transformer draws on; the overlay paints the whole film over it. */
    private fun blackFrame(file: File) {
        val bitmap = Bitmap.createBitmap(FilmExporter.WIDTH, FilmExporter.HEIGHT, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.BLACK)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 0, it) }
        bitmap.recycle()
    }
}

/**
 * The pictures an export needs at a moment: loaded when first drawn (the drawing thread waits; an export is not real
 * time) and let go once behind, so a long film never holds them all.
 */
private class ExportFrames(
    private val plan: FilmPlan,
    private val items: List<PhotoItem>,
    private val pictures: FilmPictures,
    private val clips: Map<Int, File>,
) : AutoCloseable {
    private val loaded = HashMap<Int, FilmPicture>()
    private val readers = HashMap<Int, ClipReader>()

    /** The frames of the clips on screen at [time], by shot index: each at its time into the clip. */
    fun clipsAt(time: Double): Map<Int, Bitmap> = buildMap {
        for (layer in plan.layers(time)) clipFrame(layer)?.let { (index, frame) -> put(index, frame) }
    }

    /** The clip frame of [layer], if it is a clip's (a Live Photo's only for its motion's length). */
    @Suppress("ReturnCount") // not a clip, no file, the motion is over
    private fun clipFrame(layer: FilmLayer): Pair<Int, Bitmap>? {
        val index = (plan.segments[layer.segment].content as? FilmContent.Shot)?.index ?: return null
        val file = clips[index] ?: return null
        // A Live Photo moves for its motion's length, then its still goes on.
        val motion = (plan.shots[index].kind as? FilmShotKind.LivePhoto)?.motion
        if (motion != null && layer.elapsed >= motion) return null
        val reader = readers.getOrPut(index) { ClipReader(file, PIXELS) }
        return reader.frame(layer.elapsed)?.let { index to it }
    }

    override fun close() {
        readers.values.forEach(ClipReader::close)
        readers.clear()
    }

    fun at(time: Double): Map<Int, FilmPicture> {
        val wanted = plan.upcomingShots(time, AHEAD).toSet()
        loaded.keys.retainAll(wanted)
        // A clip behind lets go of its reader.
        readers.keys.filter { it !in wanted }.forEach { readers.remove(it)?.close() }
        for (index in wanted.filter { it !in loaded }) {
            val item = items.getOrNull(index) ?: continue
            runBlocking { pictures.load(item, PIXELS) }?.let { loaded[index] = FilmPicture.of(it) }
        }
        return loaded
    }

    private companion object {
        const val AHEAD = 1.0
        const val PIXELS = 1920
    }
}

/** Fades the film's sound in at the start and out with the picture at the end (16-bit PCM). */
@OptIn(UnstableApi::class)
internal class FadeAudioProcessor(private val duration: Double) : BaseAudioProcessor() {
    private var frames = 0L
    private var rate = 0
    private var channels = 0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        rate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val output = replaceOutputBuffer(inputBuffer.remaining())
        val frameBytes = channels * 2
        while (inputBuffer.remaining() >= frameBytes) {
            val gain = gain(frames.toDouble() / rate).toFloat()
            repeat(channels) { output.putShort((inputBuffer.getShort() * gain).toInt().toShort()) }
            frames++
        }
        output.flip()
    }

    fun gain(time: Double): Double = min(time / FADE_IN, (duration - time) / FilmPlan.FADE).coerceIn(0.0, 1.0)

    override fun onFlush() {
        frames = 0
    }

    private companion object {
        const val FADE_IN = 1.0
    }
}
