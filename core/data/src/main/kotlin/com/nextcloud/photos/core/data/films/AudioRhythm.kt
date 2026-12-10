/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.films

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.nextcloud.photos.core.domain.films.BeatDetection
import com.nextcloud.photos.core.domain.films.FilmRhythm
import com.nextcloud.photos.core.logging.PhotosLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The beat of the user's own memory music (as iOS `AudioRhythm`, §15.1): the first 150 s decoded on the device to
 * mono at about 11 kHz and given to [BeatDetection]; once per file and run of the app. Null when it has no clear beat
 * or cannot be decoded: the film then keeps its steady rhythm.
 */
@Singleton
class AudioRhythm @Inject constructor() {
    private val known = ConcurrentHashMap<String, Result<FilmRhythm?>>()

    suspend fun rhythm(file: File): FilmRhythm? {
        val key = "${file.path}:${file.lastModified()}:${file.length()}"
        known[key]?.let { return it.getOrNull() }
        val found = withContext(Dispatchers.Default) {
            runCatching { decode(file)?.let { (samples, rate) -> BeatDetection.rhythm(samples, rate) } }
        }
        found.exceptionOrNull()?.let { PhotosLog.d(TAG, "Could not read the music's beat", it) }
        known[key] = found
        return found.getOrNull()
    }

    /** Mono samples of the first [SECONDS] seconds at about [TARGET_RATE] Hz, and their exact rate. */
    @Suppress("CyclomaticComplexMethod", "LongMethod", "NestedBlockDepth")
    private fun decode(file: File): Pair<FloatArray, Double>? {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var step = maxOf(1, rate / TARGET_RATE)
            val out = ArrayList<Float>(TARGET_RATE * SECONDS)
            var sum = 0f
            var summed = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            try {
                while (!outputDone && out.size < TARGET_RATE * SECONDS) {
                    if (!inputDone) {
                        val index = codec.dequeueInputBuffer(TIMEOUT_US)
                        if (index >= 0) {
                            val buffer = codec.getInputBuffer(index) ?: continue
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                    if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        step = maxOf(1, rate / TARGET_RATE)
                    } else if (index >= 0) {
                        val buffer = codec.getOutputBuffer(index)
                        if (buffer != null && info.size > 0) {
                            val shorts = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                            val frames = info.size / 2 / channels
                            for (frame in 0 until frames) {
                                var mono = 0f
                                for (channel in 0 until channels) mono += shorts.get(frame * channels + channel)
                                // Averaged down to about the target rate (a crude low-pass on the way).
                                sum += mono / channels / Short.MAX_VALUE
                                if (++summed == step) {
                                    out += sum / step
                                    sum = 0f
                                    summed = 0
                                }
                            }
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            } finally {
                codec.stop()
                codec.release()
            }
            return out.toFloatArray() to rate.toDouble() / step
        } catch (error: IOException) {
            PhotosLog.d(TAG, "Could not decode the music", error)
            return null
        } finally {
            extractor.release()
        }
    }

    private companion object {
        const val TAG = "AudioRhythm"
        const val TARGET_RATE = 11_025
        const val SECONDS = 150
        const val TIMEOUT_US = 10_000L
    }
}
