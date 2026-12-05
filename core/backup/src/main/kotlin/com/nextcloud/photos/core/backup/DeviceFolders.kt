/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.nextcloud.photos.core.data.media.DeviceExport
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.DeviceFolder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** The folders on the device that hold photos or videos (MediaStore buckets), for the backup setup (SPEC §7.18.2). */
fun interface DeviceFolderSource {
    /** Empty without media permission; with partial access only the folders of the photos the user picked. */
    suspend fun folders(): List<DeviceFolder>
}

/** Counts the photos and videos per folder while MediaStore rows are read (pure, unit-tested). */
class DeviceFolderCounter {
    private data class Key(val volume: String, val relativePath: String)

    private val folders = LinkedHashMap<Key, DeviceFolder>()

    fun add(volume: String, relativePath: String, name: String?, video: Boolean) {
        val path = relativePath.trimEnd('/') + "/"
        if (path == "/" || isOwnExport(path)) return
        val key = Key(volume, path.lowercase())
        val folder = folders[key] ?: DeviceFolder(
            volume = volume,
            relativePath = path,
            name = name?.takeIf { it.isNotBlank() } ?: path.trimEnd('/').substringAfterLast('/'),
        )
        folders[key] =
            if (video) {
                folder.copy(videoCount = folder.videoCount + 1)
            } else {
                folder.copy(
                    photoCount =
                        folder.photoCount + 1,
                )
            }
    }

    fun folders(): List<DeviceFolder> = folders.values.toList()

    /** "Save to device" writes downloads from the server there; backing them up would upload them again. */
    private fun isOwnExport(path: String): Boolean = path.trimEnd('/').substringAfterLast('/') == DeviceExport.FOLDER &&
        path.substringBefore('/') in setOf(Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_MOVIES)
}

/** Reads the buckets from MediaStore: `VOLUME_NAME` and `RELATIVE_PATH` on Android 10+, the file path before. */
class MediaStoreDeviceFolders @Inject constructor(@param:ApplicationContext private val context: Context) :
    DeviceFolderSource {

    override suspend fun folders(): List<DeviceFolder> = withContext(Dispatchers.IO) {
        if (!MediaPermissions.state(context).canBackUp) return@withContext emptyList()
        val counter = DeviceFolderCounter()
        read(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, video = false, counter)
        read(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, video = true, counter)
        counter.folders()
    }

    private fun read(uri: Uri, video: Boolean, counter: DeviceFolderCounter) {
        if (Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.Q
        ) {
            readModern(uri, video, counter)
        } else {
            readLegacy(uri, video, counter)
        }
    }

    private fun readModern(uri: Uri, video: Boolean, counter: DeviceFolderCounter) {
        val projection = arrayOf(
            MediaStore.MediaColumns.VOLUME_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
        )
        query(uri, projection) { cursor ->
            val volume = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.VOLUME_NAME)
            val path = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
            val name = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            while (cursor.moveToNext()) {
                val relativePath = cursor.getString(path) ?: continue
                val volumeName = cursor.getString(volume) ?: DeviceFolder.PRIMARY_VOLUME
                counter.add(volumeName, relativePath, cursor.getString(name), video)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun readLegacy(uri: Uri, video: Boolean, counter: DeviceFolderCounter) {
        val root = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/') + "/"
        val projection = arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        query(uri, projection) { cursor ->
            val data = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
            val name = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            while (cursor.moveToNext()) {
                cursor.getString(data)?.let { legacyLocation(it, root) }?.let { (volume, relativePath) ->
                    counter.add(volume, relativePath, cursor.getString(name), video)
                }
            }
        }
    }

    private fun query(uri: Uri, projection: Array<String>, read: (android.database.Cursor) -> Unit) {
        runCatching { context.contentResolver.query(uri, projection, null, null, null)?.use(read) }
            .onFailure { PhotosLog.w(TAG, "Reading media folders failed", it) }
    }

    companion object {
        private const val TAG = "DeviceFolders"

        /**
         * Volume and relative path of a file path before Android 10: below the phone's storage it is the primary
         * volume, below "/storage/<id>/" the SD card <id>.
         */
        fun legacyLocation(file: String, primaryRoot: String): Pair<String, String>? {
            val parent = file.substringBeforeLast('/', "")
            if (parent.isEmpty()) return null
            return when {
                file.startsWith(primaryRoot) -> DeviceFolder.PRIMARY_VOLUME to parent.removePrefix(primaryRoot) + "/"

                file.startsWith("/storage/") -> {
                    val rest = file.removePrefix("/storage/")
                    val volume = rest.substringBefore('/')
                    volume.lowercase() to rest.substringAfter('/').substringBeforeLast('/', "") + "/"
                }

                else -> null
            }
        }
    }
}
