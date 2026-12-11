/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * A video whose every frame is drawn on a canvas (the time-lapse of "Then and now", the year in review's cards), made
 * with Media3 Transformer, which needs no Play Services: H.264 at [frameRate] fps, [width] × [height], silent.
 */
@OptIn(UnstableApi::class)
class CanvasVideo(
    private val context: Context,
    val width: Int,
    val height: Int,
    private val frameRate: Int = FRAME_RATE,
) {
    /**
     * Writes [duration] seconds to [output]; [draw] paints the frame at a time (seconds) on the whole canvas, on
     * Transformer's drawing thread. [onProgress] gets 0…1. Cancelling the coroutine cancels the export.
     */
    suspend fun export(
        duration: Double,
        output: File,
        onProgress: (Float) -> Unit = {},
        draw: (Canvas, time: Double) -> Unit,
    ) {
        val folder = output.parentFile ?: throw IOException("No folder for $output")
        val frame = File(folder, "frame-${output.nameWithoutExtension.hashCode()}.png")
        withContext(Dispatchers.IO) { blackFrame(frame) }
        val overlay = object : CanvasOverlay(true) {
            override fun onDraw(canvas: Canvas, presentationTimeUs: Long) {
                draw(canvas, presentationTimeUs / MICROS)
            }
        }
        val video = EditedMediaItem.Builder(
            MediaItem.Builder()
                .setUri(Uri.fromFile(frame))
                .setImageDurationMs((duration * MILLIS).toLong())
                .build(),
        )
            .setFrameRate(frameRate)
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
        val composition = Composition.Builder(EditedMediaItemSequence.Builder(video).build()).build()
        try {
            withContext(Dispatchers.Main) { run(composition, output, onProgress) }
        } finally {
            withContext(Dispatchers.IO) { frame.delete() }
        }
    }

    private suspend fun run(composition: Composition, output: File, onProgress: (Float) -> Unit) {
        lateinit var transformer: Transformer
        coroutineScope {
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

    /** The input frame Transformer draws on; the overlay paints the whole frame over it. */
    private fun blackFrame(file: File) {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.BLACK)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 0, it) }
        bitmap.recycle()
    }

    companion object {
        const val FRAME_RATE = 30
        private const val MICROS = 1_000_000.0
        private const val MILLIS = 1_000.0
        private const val PERCENT = 100f
        private const val PROGRESS_MS = 250L
    }
}
