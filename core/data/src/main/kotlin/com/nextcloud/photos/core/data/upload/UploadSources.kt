/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.upload

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.net.toFile
import androidx.core.net.toUri
import com.nextcloud.photos.core.domain.libraryimport.ZipReader
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.network.upload.UploadContent
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** What the upload needs to know about a file on the device. */
data class SourceInfo(
    val name: String,
    val mimeType: String,
    val size: Long,
    /** Capture time (photo picker, MediaStore) or modification time (documents), epoch seconds; 0 when unknown. */
    val modifiedAt: Long,
)

/** Files on the device that are uploaded: photo picker and document URIs, shared files (SPEC §7.17, §7.24). */
interface UploadSources {
    fun describe(uri: String): SourceInfo?

    /** Keeps read access after a restart (picker and document URIs); false when the provider does not allow it. */
    fun persist(uri: String): Boolean

    /** Copies the file into the app's staging folder (for shared files, whose permission ends with the share). */
    suspend fun stage(uri: String): String

    fun content(uri: String, length: Long): UploadContent

    /** A new, empty file in the staging folder (an import's copy with the export's details written into it). */
    fun newStagingFile(): File = File.createTempFile("staged", null)

    /** Gives up what [persist] or [stage] kept, once the upload is finished. */
    fun release(uri: String, staged: Boolean)
}

@Singleton
class ContentResolverUploadSources @Inject constructor(@param:ApplicationContext private val context: Context) :
    UploadSources {

    private val resolver: ContentResolver get() = context.contentResolver
    private val staging: File get() = File(context.filesDir, STAGING).apply { mkdirs() }

    override fun describe(uri: String): SourceInfo? = runCatching {
        ZipEntryUris.decode(uri)?.let { (_, entry) ->
            val name = entry.path.substringAfterLast('/')
            return@runCatching SourceInfo(name, mimeOf(name, null), entry.size, 0)
        }
        val parsed = uri.toUri()
        if (parsed.scheme == ContentResolver.SCHEME_FILE) {
            val file = parsed.toFile()
            return@runCatching SourceInfo(file.name, mimeOf(file.name, null), file.length(), file.lastModified() / MS)
        }
        resolver.query(parsed, null, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val name = cursor.string(OpenableColumns.DISPLAY_NAME) ?: parsed.lastPathSegment ?: "upload"
            val size = cursor.long(OpenableColumns.SIZE)?.takeIf { it >= 0 } ?: sizeOf(parsed)
            // Photo picker and MediaStore: the capture time; documents: the modification time.
            val taken = cursor.long(MediaStore.MediaColumns.DATE_TAKEN)?.takeIf { it > 0 }?.div(MS)
            val modified = cursor.long(DocumentsContract.Document.COLUMN_LAST_MODIFIED)?.takeIf { it > 0 }?.div(MS)
                ?: cursor.long(MediaStore.MediaColumns.DATE_MODIFIED)?.takeIf { it > 0 }
            SourceInfo(name, mimeOf(name, resolver.getType(parsed)), size, taken ?: modified ?: 0)
        }
    }.onFailure { PhotosLog.w(TAG, "Cannot read a shared file", it) }.getOrNull()

    override fun persist(uri: String): Boolean = ZipEntryUris.isZipEntry(uri) || runCatching {
        resolver.takePersistableUriPermission(uri.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }.isSuccess

    override suspend fun stage(uri: String): String = withContext(Dispatchers.IO) {
        val target = File(staging, UUID.randomUUID().toString())
        try {
            openAt(uri.toUri(), 0).use { input ->
                target.outputStream().use { input.copyTo(it) }
            }
        } catch (e: IOException) {
            target.delete()
            throw SourceUnreadableException("Copying a shared file failed", e)
        } catch (e: SecurityException) {
            target.delete()
            throw SourceUnreadableException("No access to a shared file", e)
        }
        Uri.fromFile(target).toString()
    }

    override fun newStagingFile(): File = File(staging, UUID.randomUUID().toString()).apply { createNewFile() }

    override fun content(uri: String, length: Long): UploadContent = object : UploadContent {
        override val length: Long = length

        override fun open(offset: Long): InputStream = openAt(uri.toUri(), offset)
    }

    override fun release(uri: String, staged: Boolean) {
        // A ZIP part stays readable for the other files of the import.
        if (ZipEntryUris.isZipEntry(uri)) return
        val parsed = uri.toUri()
        if (staged) {
            if (parsed.scheme == ContentResolver.SCHEME_FILE) parsed.toFile().takeIf { it.isStaged() }?.delete()
        } else {
            runCatching { resolver.releasePersistableUriPermission(parsed, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
    }

    /** Opens the file at [offset]: seeks where the provider allows it, else skips. */
    private fun openAt(uri: Uri, offset: Long): InputStream = readable {
        val zipEntry = ZipEntryUris.decode(uri.toString())
        if (zipEntry != null) {
            // A file inside a ZIP part (library imports, SPEC §7.18.9): read from the part, the part closed with it.
            val source = DocumentSource(resolver, zipEntry.first)
            val stream = try {
                ZipReader.open(source, zipEntry.second)
            } catch (e: IOException) {
                source.close()
                throw e
            }
            return@readable object : FilterInputStream(stream) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        source.close()
                    }
                }
            }.apply { skipFully(offset) }
        }
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            FileInputStream(uri.toFile()).apply { channel.position(offset) }
        } else {
            val descriptor = resolver.openAssetFileDescriptor(uri, "r") ?: throw IOException("No content")
            val stream = descriptor.createInputStream()
            val seekable = runCatching { stream.channel.position(stream.channel.position() + offset) }.isSuccess
            if (!seekable) stream.skipFully(offset)
            stream
        }
    }

    /** Failures to read the file become [SourceUnreadableException]: the upload cannot go on by itself. */
    private fun <T> readable(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw e as? SourceUnreadableException ?: SourceUnreadableException("Cannot read the file to upload", e)
    } catch (e: SecurityException) {
        throw SourceUnreadableException("No access to the file to upload", e)
    }

    private fun InputStream.skipFully(count: Long) {
        var left = count
        while (left > 0) {
            val skipped = skip(left)
            if (skipped <= 0) {
                if (read() < 0) throw IOException("The file is shorter than expected")
                left--
            } else {
                left -= skipped
            }
        }
    }

    private fun sizeOf(uri: Uri): Long =
        runCatching { resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: -1

    private fun File.isStaged() = canonicalFile.parentFile == staging.canonicalFile

    private fun mimeOf(name: String, reported: String?): String = reported?.takeIf { it != GENERIC }
        ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
        ?: GENERIC

    private fun Cursor.string(column: String): String? =
        getColumnIndex(column).takeIf { it >= 0 && !isNull(it) }?.let(::getString)

    private fun Cursor.long(column: String): Long? =
        getColumnIndex(column).takeIf { it >= 0 && !isNull(it) }?.let(::getLong)

    private companion object {
        const val TAG = "UploadSources"
        const val STAGING = "uploads/staging"
        const val MS = 1000L
        const val GENERIC = "application/octet-stream"
    }
}
