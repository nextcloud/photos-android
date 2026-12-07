/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.DeviceMedia
import com.nextcloud.photos.core.model.DeviceMediaKey
import com.nextcloud.photos.core.model.MediaStoreCursor
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * The device's photos and videos for the backup ledger (SPEC §7.18.3). Every read returns null when MediaStore could
 * not be read (a volume that is not mounted, a provider error): a pass then changes nothing, so a failed read never
 * looks like deleted photos.
 */
interface DeviceMediaSource {
    /** Version and generation of [volume]. */
    fun cursor(volume: String): MediaStoreCursor?

    /** The files below [folders] (relative paths, subfolders included) on [volume], with what a pass compares. */
    fun keys(volume: String, folders: List<String>): List<DeviceMediaKey>?

    /** The files with these ids on [volume], as far as they still exist (not in the trash). */
    fun read(volume: String, ids: List<Long>): List<DeviceMedia>?

    /** The EXIF `DateTime` of a photo, "" when it has none, null when the file could not be read. */
    fun exifDateTime(media: DeviceMedia): String?

    /** The file's bytes. */
    fun open(volume: String, id: Long, video: Boolean): InputStream?

    /**
     * The content URI an upload reads (SPEC §7.18.5): with `ACCESS_MEDIA_LOCATION` the original bytes, so the GPS
     * position stays in the upload (§7.18.1).
     */
    fun uploadUri(volume: String, id: Long, video: Boolean): String

    /**
     * The times the upload sends, as the Files app's auto upload takes them from the file (`File.lastModified()` and
     * `BasicFileAttributes.creationTime()`, in seconds), so the Files app's conflict check (`RemoteFile.isSame`) sees
     * Photos' uploads as the same files (SPEC §7.18.4). Where the file cannot be read directly, MediaStore's
     * `DATE_MODIFIED` for both, which is what Android reports as the creation time too.
     */
    fun fileTimes(volume: String, id: Long, video: Boolean, dateModified: Long): FileTimes
}

/** `X-OC-MTime` and `X-OC-CTime` of an upload, epoch seconds. */
data class FileTimes(val modified: Long, val created: Long)

/**
 * Reads MediaStore: `VOLUME_NAME`, `RELATIVE_PATH` and on Android 11+ `GENERATION_*` with `MediaStore.getGeneration`;
 * the file path (`DATA`) on Android 9 and older. Pending (`IS_PENDING`) and trashed files are left out by MediaStore.
 * With partial access MediaStore shows only the photos the user picked.
 */
class MediaStoreDeviceMedia @Inject constructor(@param:ApplicationContext private val context: Context) :
    DeviceMediaSource {

    private val resolver get() = context.contentResolver

    override fun cursor(volume: String): MediaStoreCursor? = runCatching {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> MediaStoreCursor(
                version = MediaStore.getVersion(context, volume),
                generation = MediaStore.getGeneration(context, volume),
            )

            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> MediaStoreCursor(MediaStore.getVersion(context), null)

            else -> MediaStoreCursor(LEGACY_VERSION, null)
        }
    }.onFailure { PhotosLog.w(TAG, "MediaStore volume not readable", it) }.getOrNull()

    override fun keys(volume: String, folders: List<String>): List<DeviceMediaKey>? {
        if (folders.isEmpty()) return emptyList()
        val result = ArrayList<DeviceMediaKey>()
        for (video in listOf(false, true)) {
            val ok = if (modern) {
                val projection = buildList {
                    addAll(listOf(ID, RELATIVE_PATH, DISPLAY_NAME, SIZE, DATE_MODIFIED))
                    if (withGenerations) add(GENERATION_MODIFIED)
                }
                val selection = folders.joinToString(" OR ") { "$RELATIVE_PATH LIKE ? ESCAPE '\\'" }
                val args = folders.map { escapeLike(it.trimEnd('/') + "/") + "%" }
                query(collection(volume, video), projection, selection, args) { cursor ->
                    result += DeviceMediaKey(
                        id = cursor.getLong(0),
                        relativePath = cursor.getString(1).orEmpty(),
                        displayName = cursor.getString(2).orEmpty(),
                        size = cursor.getLong(SIZE_INDEX),
                        dateModified = cursor.getLong(DATE_MODIFIED_INDEX),
                        generationModified = if (withGenerations) cursor.getLong(GENERATION_INDEX) else null,
                    )
                }
            } else {
                val prefixes = folders.map { it.trimEnd('/').lowercase(Locale.ROOT) + "/" }
                query(collection(volume, video), listOf(ID, DATA, SIZE, DATE_MODIFIED), null, emptyList()) { cursor ->
                    val location = legacy(cursor.getString(1)) ?: return@query
                    if (location.volume != volume) return@query
                    if (prefixes.none { location.relativePath.lowercase(Locale.ROOT).startsWith(it) }) return@query
                    result += DeviceMediaKey(
                        id = cursor.getLong(0),
                        relativePath = location.relativePath,
                        displayName = location.name,
                        size = cursor.getLong(2),
                        dateModified = cursor.getLong(LEGACY_DATE_MODIFIED_INDEX),
                    )
                }
            }
            if (!ok) return null
        }
        return result
    }

    override fun read(volume: String, ids: List<Long>): List<DeviceMedia>? {
        val result = ArrayList<DeviceMedia>()
        for (chunk in ids.chunked(QUERY_CHUNK)) {
            for (video in listOf(false, true)) {
                val selection = "$ID IN (${chunk.joinToString(",") { "?" }})"
                val ok = query(collection(volume, video), fullProjection, selection, chunk.map { it.toString() }) {
                    row(it, volume, video)?.let(result::add)
                }
                if (!ok) return null
            }
        }
        return result
    }

    override fun exifDateTime(media: DeviceMedia): String? = runCatching {
        open(media.volume, media.id, media.video)?.use { ExifInterface(it).getAttribute(ExifInterface.TAG_DATETIME) }
            .orEmpty()
    }.onFailure { PhotosLog.w(TAG, "EXIF not readable", it) }.getOrNull()

    override fun open(volume: String, id: Long, video: Boolean): InputStream? =
        resolver.openInputStream(original(ContentUris.withAppendedId(collection(volume, video), id)))

    override fun uploadUri(volume: String, id: Long, video: Boolean): String =
        original(ContentUris.withAppendedId(collection(volume, video), id)).toString()

    override fun fileTimes(volume: String, id: Long, video: Boolean, dateModified: Long): FileTimes {
        val fallback = FileTimes(dateModified, dateModified)
        var path: String? = null
        val ok = query(collection(volume, video), listOf(DATA), "$ID = ?", listOf(id.toString())) {
            path = it.getString(0)
        }
        val file = path?.takeIf { ok }?.let(::File)?.takeIf { it.canRead() } ?: return fallback
        return runCatching {
            val modified = file.lastModified() / MILLIS
            val created = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).creationTime()
                .to(TimeUnit.SECONDS)
            if (modified > 0) FileTimes(modified, created.takeIf { it > 0 } ?: modified) else fallback
        }.onFailure { PhotosLog.w(TAG, "File times not readable", it) }.getOrDefault(fallback)
    }

    /** The original bytes with their location (Android 10+), when the app may see locations. */
    private fun original(uri: Uri): Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
    ) {
        MediaStore.setRequireOriginal(uri)
    } else {
        uri
    }

    private val modern get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    private val withGenerations get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    private val fullProjection: List<String>
        get() = buildList {
            add(ID)
            if (modern) addAll(listOf(VOLUME_NAME, RELATIVE_PATH, DISPLAY_NAME)) else add(DATA)
            addAll(listOf(MIME_TYPE, SIZE, DATE_TAKEN, DATE_MODIFIED, DATE_ADDED))
            if (withGenerations) addAll(listOf(GENERATION_ADDED, GENERATION_MODIFIED, IS_FAVORITE))
        }

    private fun row(cursor: Cursor, volume: String, video: Boolean): DeviceMedia? {
        fun long(column: String) =
            cursor.getColumnIndexOrThrow(column).let { if (cursor.isNull(it)) null else cursor.getLong(it) }
        fun string(column: String) = cursor.getString(cursor.getColumnIndexOrThrow(column))
        val location = if (modern) {
            Location(string(VOLUME_NAME) ?: volume, string(RELATIVE_PATH).orEmpty(), string(DISPLAY_NAME).orEmpty())
        } else {
            legacy(string(DATA)) ?: return null
        }
        return DeviceMedia(
            id = cursor.getLong(cursor.getColumnIndexOrThrow(ID)),
            volume = location.volume,
            relativePath = location.relativePath,
            displayName = location.name,
            mimeType = string(MIME_TYPE),
            video = video,
            size = long(SIZE) ?: 0,
            dateTaken = long(DATE_TAKEN)?.takeIf { it > 0 },
            dateModified = long(DATE_MODIFIED) ?: 0,
            dateAdded = long(DATE_ADDED) ?: 0,
            generationAdded = if (withGenerations) long(GENERATION_ADDED) else null,
            generationModified = if (withGenerations) long(GENERATION_MODIFIED) else null,
            favorite = withGenerations && long(IS_FAVORITE) == 1L,
        )
    }

    /** Images or video of [volume]; before Android 10 there is only "external". */
    private fun collection(volume: String, video: Boolean): Uri = when {
        modern && video -> MediaStore.Video.Media.getContentUri(volume)
        modern -> MediaStore.Images.Media.getContentUri(volume)
        video -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        else -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    }

    /** Runs a query; false when it failed or returned no cursor. */
    private fun query(
        uri: Uri,
        projection: List<String>,
        selection: String?,
        args: List<String>,
        each: (Cursor) -> Unit,
    ) = runCatching {
        resolver.query(uri, projection.toTypedArray(), selection, args.toTypedArray(), null)?.use { cursor ->
            while (cursor.moveToNext()) each(cursor)
            true
        } ?: false
    }.onFailure { PhotosLog.w(TAG, "MediaStore query failed", it) }.getOrDefault(false)

    private data class Location(val volume: String, val relativePath: String, val name: String)

    @Suppress("DEPRECATION")
    private fun legacy(data: String?): Location? {
        if (data == null) return null
        val root = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/') + "/"
        val (volume, relativePath) = MediaStoreDeviceFolders.legacyLocation(data, root) ?: return null
        return Location(volume, relativePath, data.substringAfterLast('/'))
    }

    private fun escapeLike(value: String) = value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    @Suppress("DEPRECATION", "InlinedApi")
    private companion object {
        const val TAG = "DeviceMedia"
        const val LEGACY_VERSION = "legacy"
        const val QUERY_CHUNK = 500
        const val MILLIS = 1000L
        const val SIZE_INDEX = 3
        const val DATE_MODIFIED_INDEX = 4
        const val GENERATION_INDEX = 5
        const val LEGACY_DATE_MODIFIED_INDEX = 3
        const val ID = MediaStore.MediaColumns._ID
        const val VOLUME_NAME = MediaStore.MediaColumns.VOLUME_NAME
        const val RELATIVE_PATH = MediaStore.MediaColumns.RELATIVE_PATH
        const val DISPLAY_NAME = MediaStore.MediaColumns.DISPLAY_NAME
        const val DATA = MediaStore.MediaColumns.DATA
        const val MIME_TYPE = MediaStore.MediaColumns.MIME_TYPE
        const val SIZE = MediaStore.MediaColumns.SIZE
        const val DATE_TAKEN = MediaStore.MediaColumns.DATE_TAKEN
        const val DATE_MODIFIED = MediaStore.MediaColumns.DATE_MODIFIED
        const val DATE_ADDED = MediaStore.MediaColumns.DATE_ADDED
        const val GENERATION_ADDED = MediaStore.MediaColumns.GENERATION_ADDED
        const val GENERATION_MODIFIED = MediaStore.MediaColumns.GENERATION_MODIFIED
        const val IS_FAVORITE = MediaStore.MediaColumns.IS_FAVORITE
    }
}
