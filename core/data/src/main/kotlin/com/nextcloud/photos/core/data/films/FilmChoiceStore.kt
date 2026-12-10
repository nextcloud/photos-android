/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.films

import android.content.Context
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.FilmChoice
import com.nextcloud.photos.core.model.FilmSoundtrack
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The style and music chosen for each memory's film, on this device (as iOS `FilmChoiceStore`, SPEC §8 / iOS §16.6):
 * a memory's id is stable, so the choice comes back when it is played again; the least recently used are let go
 * after [LIMIT]. Kept as iOS keeps them (`memoryFilmChoices`: memory id → `{"choice": {"style", "soundtrack"},
 * "used": seconds since 2001}`), so the same entries can follow the user between devices once settings are synced.
 */
@Singleton
class FilmChoiceStore internal constructor(private val file: File, private val now: () -> Long) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(File(context.filesDir, FILE_NAME), System::currentTimeMillis)

    private val lock = Mutex()

    /** The choice for [memoryId]; without one the standard (the user's music if they chose one, else the style's). */
    suspend fun choice(memoryId: String, hasOwnMusic: Boolean): FilmChoice {
        val entry = lock.withLock { read() }[memoryId] ?: return FilmChoice.standard(hasOwnMusic)
        // The user's music was removed since: the style's score instead.
        return if (entry.choice.soundtrack == FilmSoundtrack.MINE && !hasOwnMusic) {
            entry.choice.copy(soundtrack = FilmSoundtrack.STYLE)
        } else {
            entry.choice
        }
    }

    suspend fun save(memoryId: String, choice: FilmChoice) = lock.withLock {
        val all = read().toMutableMap()
        all[memoryId] = Entry(choice, (now() - REFERENCE_EPOCH_MS) / MILLIS_PER_SECOND)
        if (all.size > LIMIT) {
            all.entries.sortedBy { it.value.used }.take(all.size - LIMIT).forEach { all.remove(it.key) }
        }
        write(all)
    }

    @Serializable
    internal data class Entry(val choice: FilmChoice, val used: Double)

    private suspend fun read(): Map<String, Entry> = withContext(Dispatchers.IO) {
        val text = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull() ?: return@withContext emptyMap()
        try {
            json.decodeFromString<Map<String, Entry>>(text)
        } catch (_: SerializationException) {
            emptyMap()
        } catch (_: IllegalArgumentException) {
            emptyMap()
        }
    }

    private suspend fun write(entries: Map<String, Entry>) = withContext(Dispatchers.IO) {
        runCatching {
            file.parentFile?.mkdirs()
            val temporary = File(file.path + ".tmp")
            temporary.writeText(json.encodeToString(entries))
            temporary.renameTo(file)
        }.onFailure { PhotosLog.w(TAG, "Could not store the film choices", it) }
    }

    companion object {
        /** At most this many memories keep their choice. */
        const val LIMIT = 300

        private const val FILE_NAME = "memory-film-choices.json"
        private const val TAG = "FilmChoices"

        /** 2001-01-01T00:00:00Z, the epoch of Foundation's `Date` that iOS writes. */
        private const val REFERENCE_EPOCH_MS = 978_307_200_000L
        private const val MILLIS_PER_SECOND = 1_000.0
        private val json = Json { ignoreUnknownKeys = true }
    }
}
