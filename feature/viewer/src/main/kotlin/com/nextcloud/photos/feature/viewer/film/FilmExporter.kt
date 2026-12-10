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
import com.nextcloud.photos.core.domain.films.FilmPlan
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
 * the same plan (pictures at up to 1920 px, clips as their still), the music looped and faded in and out. Without
 * music the video is silent.
 */
@OptIn(UnstableApi::class)
class FilmExporter(private val context: Context, private val pictures: FilmPictures) {
    /** Exports [plan] to [output]; [onProgress] gets 0…1. Cancelling the coroutine cancels the export. */
    suspend fun export(
        plan: FilmPlan,
        items: List<PhotoItem>,
        texts: FilmTexts,
        music: File?,
        output: File,
        onProgress: (Float) -> Unit,
    ) {
        val folder = output.parentFile ?: throw IOException("No folder for $output")
        val frame = File(folder, "frame.png")
        withContext(Dispatchers.IO) { blackFrame(frame) }
        val renderer = FilmRenderer(WIDTH, HEIGHT, plan.style)
        val frames = ExportFrames(plan, items, pictures)
        val overlay = object : CanvasOverlay(true) {
            override fun onDraw(canvas: Canvas, presentationTimeUs: Long) {
                val time = presentationTimeUs / MICROS
                renderer.drawFrame(canvas, plan, time, frames.at(time), texts)
            }
        }
        val durationMs = (plan.duration * MILLIS).toLong()
        val video = EditedMediaItem.Builder(
            MediaItem.Builder().setUri(Uri.fromFile(frame)).setImageDurationMs(durationMs).build(),
        )
            .setFrameRate(FRAME_RATE)
            .setEffects(
                Effects(
                    ImmutableList.of(),
                    ImmutableList.of<Effect>(
                        Presentation.createForWidthAndHeight(WIDTH, HEIGHT, Presentation.LAYOUT_SCALE_TO_FIT),
                        OverlayEffect(ImmutableList.of<TextureOverlay>(overlay)),
                    ),
                ),
            )
            .build()
        val sequences = mutableListOf(EditedMediaItemSequence.Builder(video).build())
        if (music != null) {
            val sound = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(music))).setRemoveVideo(true).build()
            sequences += EditedMediaItemSequence.Builder(sound).setIsLooping(true).build()
        }
        val composition = Composition.Builder(sequences)
            .setEffects(
                Effects(ImmutableList.of<AudioProcessor>(FadeAudioProcessor(plan.duration)), ImmutableList.of()),
            )
            .build()
        withContext(Dispatchers.Main) { run(composition, output, onProgress) }
    }

    private suspend fun run(composition: Composition, output: File, onProgress: (Float) -> Unit) {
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
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.BLACK)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 0, it) }
        bitmap.recycle()
    }

    companion object {
        const val WIDTH = 1920
        const val HEIGHT = 1080
        const val FRAME_RATE = 30
        private const val MICROS = 1_000_000.0
        private const val MILLIS = 1_000.0
        private const val PERCENT = 100f
        private const val PROGRESS_MS = 250L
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
) {
    private val loaded = HashMap<Int, FilmPicture>()

    fun at(time: Double): Map<Int, FilmPicture> {
        val wanted = plan.upcomingShots(time, AHEAD).toSet()
        loaded.keys.retainAll(wanted)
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
