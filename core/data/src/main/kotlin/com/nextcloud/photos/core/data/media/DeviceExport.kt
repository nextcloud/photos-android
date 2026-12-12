/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject

/**
 * "Save to device" (SPEC §7.3): copies the original into MediaStore under Pictures/Nextcloud Photos (videos under
 * Movies/Nextcloud Photos), unchanged, so EXIF date and location stay; the capture time becomes DATE_TAKEN.
 */
class DeviceExport @Inject constructor(@param:ApplicationContext private val context: Context) {

    suspend fun save(item: MediaItem, original: File): Uri =
        save(item.name, item.mimeType, item.captureTime, item.kind == MediaKind.VIDEO, original)

    /** The same for a file that is not in the index (a public album's photo, SH-6). */
    suspend fun save(name: String, mimeType: String, captureTime: Long, video: Boolean, original: File): Uri =
        withContext(Dispatchers.IO) { insert(name, mimeType, captureTime, video, original) }

    @Suppress("ThrowsCount") // MediaStore refuses the file, cannot write it, or the copy fails
    private fun insert(name: String, mimeType: String, captureTime: Long, video: Boolean, original: File): Uri {
        val collection = if (video) {
            MediaStore.Video.Media.getContentUri(volume())
        } else {
            MediaStore.Images.Media.getContentUri(volume())
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.DATE_TAKEN, captureTime * MILLIS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val base = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$base/$FOLDER")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(collection, values) ?: throw IOException("MediaStore refused the file")
        try {
            resolver.openOutputStream(uri)?.use { output -> original.inputStream().use { it.copyTo(output) } }
                ?: throw IOException("Cannot write to MediaStore")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    private fun volume(): String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        MediaStore.VOLUME_EXTERNAL_PRIMARY
    } else {
        "external"
    }

    companion object {
        /** Below Pictures and Movies; backup leaves these folders out (SPEC §7.18.2). */
        const val FOLDER = "Nextcloud Photos"
        private const val MILLIS = 1000L
    }
}
