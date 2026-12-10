/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.upload

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.net.toUri
import com.nextcloud.photos.core.domain.libraryimport.RandomAccessSource
import com.nextcloud.photos.core.domain.libraryimport.ZipEntry
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer

/**
 * A ZIP part picked with the system's file picker (SPEC §7.18.9), read in place through its file descriptor: a
 * Takeout part of 50 GB is never copied.
 */
class DocumentSource(resolver: ContentResolver, uri: Uri) : RandomAccessSource {
    private val descriptor: ParcelFileDescriptor =
        resolver.openFileDescriptor(uri, "r") ?: throw IOException("No content")
    private val stream = FileInputStream(descriptor.fileDescriptor)
    private val channel = stream.channel

    override val size: Long get() = channel.size()

    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int =
        channel.read(ByteBuffer.wrap(buffer, offset, length), position)

    override fun close() {
        runCatching { stream.close() }
        descriptor.close()
    }
}

/**
 * A file inside a ZIP part as the upload queue keeps it (SPEC §7.18.9): the part's document URI and where the entry
 * is in it, so the upload reads it from the part, also after a restart, without unpacking it first.
 * `nc-photos-zip:?zip=<document>&path=<entry>&offset=…&compressed=…&size=…&method=…&crc=…`.
 */
object ZipEntryUris {
    const val SCHEME = "nc-photos-zip"
    private const val ZIP = "zip"
    private const val PATH = "path"
    private const val OFFSET = "offset"
    private const val COMPRESSED = "compressed"
    private const val SIZE = "size"
    private const val METHOD = "method"
    private const val CRC = "crc"

    fun encode(zip: String, entry: ZipEntry): String = "$SCHEME:?" + listOf(
        ZIP to zip,
        PATH to entry.path,
        OFFSET to entry.localHeaderOffset.toString(),
        COMPRESSED to entry.compressedSize.toString(),
        SIZE to entry.size.toString(),
        METHOD to entry.method.toString(),
        CRC to entry.crc32.toString(),
    ).joinToString("&") { (key, value) -> "$key=${Uri.encode(value)}" }

    fun isZipEntry(uri: String): Boolean = uri.startsWith("$SCHEME:")

    /** The part's document URI and the entry, or null for another URI. */
    fun decode(uri: String): Pair<Uri, ZipEntry>? {
        if (!isZipEntry(uri)) return null
        val values = uri.substringAfter('?').split('&').mapNotNull { pair ->
            val key = pair.substringBefore('=', "")
            if (key.isEmpty()) null else key to Uri.decode(pair.substringAfter('='))
        }.toMap()
        val zip = values[ZIP] ?: return null
        val entry = runCatching {
            ZipEntry(
                path = values.getValue(PATH),
                compressedSize = values.getValue(COMPRESSED).toLong(),
                size = values.getValue(SIZE).toLong(),
                method = values.getValue(METHOD).toInt(),
                crc32 = values.getValue(CRC).toLong(),
                localHeaderOffset = values.getValue(OFFSET).toLong(),
                isEncrypted = false,
            )
        }.getOrNull() ?: return null
        return zip.toUri() to entry
    }
}
