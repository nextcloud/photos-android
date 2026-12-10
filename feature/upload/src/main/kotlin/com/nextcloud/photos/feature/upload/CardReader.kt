/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.exifinterface.media.ExifInterface
import com.nextcloud.photos.core.domain.cardimport.CardItem
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.MediaKind
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/** What a card holds: its media files, its name and the camera that wrote them. */
data class CardScan(val name: String, val items: List<CardItem>, val camera: String?)

/** Reads a camera, memory card or drive (SPEC §7.18.9). */
fun interface CardSource {
    /** The media files below [tree] (a document tree), [onCount] as they are found. */
    suspend fun read(tree: String, onCount: (Int) -> Unit): CardScan
}

/**
 * A card, drive or camera the user picked with the system's folder picker (a document tree): an SD card or USB drive
 * (external storage), a camera over USB (Android's MTP/PTP documents provider), or any folder. Every folder below it
 * is read (hidden ones left out); the capture time comes from the file's EXIF (local time of the camera, read in this
 * device's time zone when the camera wrote no offset, as iOS), else its modification time.
 */
class DocumentTreeCardSource @Inject constructor(@param:ApplicationContext private val context: Context) : CardSource {
    private val resolver get() = context.contentResolver

    override suspend fun read(tree: String, onCount: (Int) -> Unit): CardScan = withContext(Dispatchers.IO) {
        val uri = Uri.parse(tree)
        // Access to the card stays while its files upload, also after a restart.
        runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val root = DocumentsContract.getTreeDocumentId(uri)
        val name = nameOf(DocumentsContract.buildDocumentUriUsingTree(uri, root)) ?: ""
        val items = mutableListOf<CardItem>()
        var camera: String? = null
        val folders = ArrayDeque(listOf(root to ""))
        while (folders.isNotEmpty()) {
            ensureActive()
            val (id, path) = folders.removeFirst()
            children(uri, id).forEach { child ->
                when {
                    child.name.startsWith(".") -> Unit

                    child.mime == Document.MIME_TYPE_DIR -> folders += child.id to joined(path, child.name)

                    CardItem.isMedia(child.name) -> {
                        val document = DocumentsContract.buildDocumentUriUsingTree(uri, child.id)
                        val kind = CardItem.kindOf(child.name)
                        val exif = if (kind == MediaKind.IMAGE) exifOf(document) else null
                        if (camera == null) camera = exif?.camera
                        items += CardItem(
                            id = document.toString(),
                            name = child.name,
                            folder = path,
                            size = child.size,
                            capturedAt = exif?.capturedAt ?: child.modified?.div(MILLIS),
                            kind = kind,
                        )
                        onCount(items.size)
                    }
                }
            }
        }
        CardScan(name, items, camera)
    }

    private class Child(val id: String, val name: String, val mime: String?, val size: Long, val modified: Long?)

    private fun children(tree: Uri, parent: String): List<Child> {
        val columns = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
        )
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        return runCatching {
            resolver.query(children, columns, null, null, null)?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add(
                            Child(
                                id = cursor.getString(ID),
                                name = cursor.getString(NAME).orEmpty(),
                                mime = cursor.getString(MIME),
                                size = if (cursor.isNull(SIZE)) 0 else cursor.getLong(SIZE),
                                modified = if (cursor.isNull(MODIFIED)) {
                                    null
                                } else {
                                    cursor.getLong(MODIFIED).takeIf {
                                        it >
                                            0
                                    }
                                },
                            ),
                        )
                    }
                }
            }.orEmpty()
        }.onFailure { PhotosLog.w(TAG, "A folder of the card cannot be read", it) }.getOrDefault(emptyList())
    }

    private fun nameOf(document: Uri): String? = runCatching {
        resolver.query(document, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private class Exif(val capturedAt: Long?, val camera: String?)

    private fun exifOf(document: Uri): Exif? = try {
        resolver.openFileDescriptor(document, "r")?.use { descriptor ->
            val exif = ExifInterface(descriptor.fileDescriptor)
            Exif(
                capturedAt = captureTime(
                    exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
                    exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
                ),
                camera = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
    } catch (e: IOException) {
        PhotosLog.w(TAG, "No EXIF", e)
        null
    } catch (e: SecurityException) {
        PhotosLog.w(TAG, "No access to a file of the card", e)
        null
    }

    companion object {
        private const val TAG = "CardReader"
        private const val MILLIS = 1000
        private const val ID = 0
        private const val NAME = 1
        private const val MIME = 2
        private const val SIZE = 3
        private const val MODIFIED = 4
        private val EXIF_TIME = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

        private fun joined(path: String, name: String) = if (path.isEmpty()) name else "$path/$name"

        /** An EXIF time with its offset, else in [zone] (cameras write local time); epoch seconds. */
        fun captureTime(time: String?, offset: String?, zone: ZoneId = ZoneId.systemDefault()): Long? {
            val local = runCatching { LocalDateTime.parse(time?.trim(), EXIF_TIME) }.getOrNull() ?: return null
            val parsedOffset = offset?.let { runCatching { ZoneOffset.of(it.trim()) }.getOrNull() }
            return if (parsedOffset != null) {
                OffsetDateTime.of(local, parsedOffset).toEpochSecond()
            } else {
                local.atZone(zone).toEpochSecond()
            }
        }
    }
}
