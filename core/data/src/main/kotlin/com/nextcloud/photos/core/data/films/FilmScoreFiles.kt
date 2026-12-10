/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.films

import android.content.Context
import com.nextcloud.photos.core.domain.films.FilmScore
import com.nextcloud.photos.core.domain.films.ScoreSynth
import com.nextcloud.photos.core.logging.PhotosLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The film styles' music as WAV files (as iOS `ScoreSynth.file(for:)`): made on the device on first use (about a
 * second of work, [ScoreSynth]) and kept in the cache; made again when the system clears it or the music changes.
 */
@Singleton
class FilmScoreFiles internal constructor(private val folder: File) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.cacheDir, FOLDER))

    private val lock = Mutex()

    /** The score's file if it was made already. */
    fun existing(mood: FilmScore.Mood): File? = path(mood).takeIf { it.isFile }

    /** The score's file, made first if needed; null when it cannot be written. */
    suspend fun file(mood: FilmScore.Mood): File? = existing(mood) ?: lock.withLock {
        existing(mood) ?: withContext(Dispatchers.Default) {
            val target = path(mood)
            val bytes = ScoreSynth.wav(ScoreSynth.render(FilmScore(mood)))
            try {
                folder.mkdirs()
                // Written next to it first: a half-written file is never taken for a finished one.
                val partial = File(folder, "${UUID.randomUUID()}.partial")
                partial.writeBytes(bytes)
                if (!partial.renameTo(target)) {
                    partial.delete()
                    return@withContext null
                }
                target
            } catch (error: IOException) {
                PhotosLog.w(TAG, "Could not write the film music", error)
                null
            }
        }
    }

    private fun path(mood: FilmScore.Mood) = File(folder, "${mood.id}-v${ScoreSynth.VERSION}.wav")

    private companion object {
        const val FOLDER = "FilmScores"
        const val TAG = "FilmScores"
    }
}
