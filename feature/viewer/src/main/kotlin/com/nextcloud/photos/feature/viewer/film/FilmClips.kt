/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.core.graphics.scale
import com.nextcloud.photos.core.model.MediaItem
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The clips of a memory film as files on the device, for their frames and their sound in the video export (as iOS,
 * which reads the originals): null when one cannot be had (offline); it then shows as its still.
 */
fun interface FilmClips {
    suspend fun file(item: MediaItem): File?

    companion object {
        /** No clips (tests): videos show as their stills, and the film has no clip sound. */
        val None = FilmClips { null }
    }
}

/**
 * Reads the frames of one clip in the order the export draws them (as iOS `ClipReader`): the frame at a time of the
 * clip, scaled to at most [maxPixels] on its long edge; past its end the last frame holds.
 */
internal class ClipReader(file: File, private val maxPixels: Int) : AutoCloseable {
    private val retriever = MediaMetadataRetriever().apply { setDataSource(file.path) }

    /** The clip's length in seconds; 0 when unknown. */
    val duration: Double =
        (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / MILLIS

    private val size: Pair<Int, Int>? = run {
        val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()
        if (w <= 0 || h <= 0) return@run null
        if (rotation == QUARTER || rotation == THREE_QUARTERS) h to w else w to h
    }
    private var last: Bitmap? = null
    private var lastMicros = -1L

    /** The frame at [time] seconds into the clip; null when the clip has none there. */
    fun frame(time: Double): Bitmap? {
        val end = max(0.0, duration - LAST_FRAME)
        val micros = (time.coerceIn(0.0, end) * MICROS).toLong() / STEP_MICROS * STEP_MICROS
        if (micros == lastMicros) return last
        val frame = read(micros) ?: return last
        last?.takeIf { it !== frame }?.recycle()
        last = frame
        lastMicros = micros
        return frame
    }

    private fun read(micros: Long): Bitmap? {
        val (width, height) = size ?: return null
        val scale = minOf(1.0, maxPixels.toDouble() / max(width, height))
        val targetWidth = max(1, (width * scale).roundToInt())
        val targetHeight = max(1, (height * scale).roundToInt())
        val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(micros, MediaMetadataRetriever.OPTION_CLOSEST, targetWidth, targetHeight)
        } else {
            retriever.getFrameAtTime(micros, MediaMetadataRetriever.OPTION_CLOSEST)
        } ?: return null
        if (frame.width <= targetWidth && frame.height <= targetHeight) return frame
        return frame.scale(targetWidth, targetHeight, filter = true).also { if (it !== frame) frame.recycle() }
    }

    override fun close() {
        last?.recycle()
        last = null
        retriever.release()
    }

    private companion object {
        const val MILLIS = 1_000.0
        const val MICROS = 1_000_000.0

        /** Frames at the film's 30 per second: a frame asked for twice is read once. */
        const val STEP_MICROS = 33_333L

        /** The last frame is a little before the end; at the very end there may be none. */
        const val LAST_FRAME = 0.05
        const val QUARTER = 90
        const val THREE_QUARTERS = 270
    }
}
