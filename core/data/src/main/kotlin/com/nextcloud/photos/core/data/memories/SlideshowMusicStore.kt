/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.memories

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.nextcloud.photos.core.data.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** The music of memory slideshows: the chosen file's [title] and the copy that plays. */
data class SlideshowMusic(val title: String, val file: File)

/**
 * Music for memory slideshows (ME-4, as iOS `SlideshowMusicStore`): optional and off by default; the app ships none.
 * The user picks an audio file, which is copied into the app (outside Android backup: a restored settings file
 * without the copy means no music); one choice for all memory slideshows.
 */
@Singleton
class SlideshowMusicStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) {
    private val file: File get() = File(context.noBackupFilesDir, FILE_NAME)

    /** The chosen music, or null when there is none (or its copy is gone). */
    val music: Flow<SlideshowMusic?> = settings.settings.map { it.slideshowMusic }.distinctUntilChanged().map { name ->
        name?.let { SlideshowMusic(it, file) }?.takeIf { withContext(Dispatchers.IO) { it.file.isFile } }
    }

    /** Copies the audio file [uri] (from the system file picker) and makes it the music; false if it can't be read. */
    suspend fun choose(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val target = file
        val partial = File(target.path + PARTIAL)
        val copied = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                partial.outputStream().use { input.copyTo(it) }
            } != null
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
        if (!copied || !partial.renameTo(target)) {
            partial.delete()
            return@withContext false
        }
        settings.setSlideshowMusic(displayName(uri))
        true
    }

    /** "No music". */
    suspend fun clear() {
        settings.setSlideshowMusic(null)
        withContext(Dispatchers.IO) { file.delete() }
    }

    /** The file's name without its extension ("Summer.mp3" → "Summer"). */
    private fun displayName(uri: Uri): String {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            ?: uri.lastPathSegment.orEmpty()
        return name.substringBeforeLast('.').ifBlank { name }
    }

    private companion object {
        const val FILE_NAME = "slideshow-music"
        const val PARTIAL = ".partial"
    }
}
