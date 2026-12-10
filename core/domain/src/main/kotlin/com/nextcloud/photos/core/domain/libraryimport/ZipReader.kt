/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
// The ZIP format's field offsets and checks, as iOS `ZipReader` reads them.
@file:Suppress("MagicNumber", "ThrowsCount", "NestedBlockDepth")

package com.nextcloud.photos.core.domain.libraryimport

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** Bytes that can be read at any position: a ZIP part picked with the system's file picker, or a file. */
interface RandomAccessSource : Closeable {
    val size: Long

    /** Reads up to [length] bytes at [position] into [buffer]; -1 at the end. Safe to call from several threads. */
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int
}

/** A file on disk as a [RandomAccessSource] (tests, ZIPs unpacked from ZIP parts). */
class FileSource(file: File) : RandomAccessSource {
    private val handle = RandomAccessFile(file, "r")
    private val channel = handle.channel

    override val size: Long get() = channel.size()

    override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int =
        channel.read(java.nio.ByteBuffer.wrap(buffer, offset, length), position)

    override fun close() = handle.close()
}

/** Why a ZIP or one of its entries cannot be read. */
class ZipException(val reason: Reason, val entry: String? = null) : IOException("$reason ${entry.orEmpty()}") {
    enum class Reason { NOT_A_ZIP, TRUNCATED, UNSUPPORTED_METHOD, ENCRYPTED, CHECKSUM_MISMATCH, CORRUPT }
}

/**
 * An entry of a ZIP archive. Everything needed to read it again later is here, so an upload can read it from the
 * archive after the app was restarted.
 *
 * @param path path inside the archive, with `/` separators
 */
data class ZipEntry(
    val path: String,
    val compressedSize: Long,
    val size: Long,
    val method: Int,
    val crc32: Long,
    val localHeaderOffset: Long,
    val isEncrypted: Boolean,
) {
    val isDirectory: Boolean get() = path.endsWith("/")
}

/**
 * Reads the entries of a ZIP archive one at a time, without unpacking the whole archive (a Google Takeout export is
 * often tens of gigabytes, split into 2–50 GB parts), as iOS `ZipReader`. Stored and deflated entries, ZIP64; no
 * encryption.
 */
class ZipReader(
    val source: RandomAccessSource,
    /** Where the part is (a document URI), so its files can be read from it later; null for a temporary copy. */
    val document: String? = null,
) : Closeable {
    val entries: List<ZipEntry> = readCentralDirectory(source)

    /** The entry's content in memory (sidecars, album metadata). Refuses entries above [limit]. */
    fun data(entry: ZipEntry, limit: Long = DEFAULT_LIMIT): ByteArray {
        if (entry.size > limit) throw ZipException(ZipException.Reason.CORRUPT, entry.path)
        return open(entry).use { it.readBytes() }
    }

    /** Writes the entry into [target]. */
    fun extract(entry: ZipEntry, target: File) {
        open(entry).use { input -> target.outputStream().use { input.copyTo(it, CHUNK) } }
    }

    /** The entry's content as a stream; the CRC-32 is checked when its end is read. */
    fun open(entry: ZipEntry): InputStream = open(source, entry)

    override fun close() = source.close()

    companion object {
        const val DEFAULT_LIMIT = 4L shl 20
        private const val CHUNK = 1 shl 20
        private const val END_SIGNATURE = 0x06054b50L
        private const val ZIP64_LOCATOR_SIGNATURE = 0x07064b50L
        private const val ZIP64_END_SIGNATURE = 0x06064b50L
        private const val CENTRAL_SIGNATURE = 0x02014b50L
        private const val LOCAL_SIGNATURE = 0x04034b50L
        private const val END_RECORD = 22
        private const val MAX_COMMENT = 65_535
        private const val ZIP64_LOCATOR = 20
        private const val ZIP64_END_RECORD = 56
        private const val CENTRAL_HEADER = 46
        private const val LOCAL_HEADER = 30
        private const val MAX_16 = 0xFFFF
        private const val MAX_32 = 0xFFFF_FFFFL
        private const val ZIP64_EXTRA = 0x0001
        private const val FLAG_ENCRYPTED = 0x0001
        const val STORED = 0
        const val DEFLATED = 8

        /** Opens [entry] of the ZIP in [source] (also for uploads, which keep only the entry). */
        fun open(source: RandomAccessSource, entry: ZipEntry): InputStream {
            if (entry.isEncrypted) throw ZipException(ZipException.Reason.ENCRYPTED, entry.path)
            if (entry.method != STORED && entry.method != DEFLATED) {
                throw ZipException(ZipException.Reason.UNSUPPORTED_METHOD, entry.path)
            }
            val header = readFully(source, entry.localHeaderOffset, LOCAL_HEADER)
            if (header.size != LOCAL_HEADER || header.u32(0) != LOCAL_SIGNATURE) {
                throw ZipException(ZipException.Reason.CORRUPT, entry.path)
            }
            val skip = header.u16(26).toLong() + header.u16(28)
            return EntryStream(source, entry, entry.localHeaderOffset + LOCAL_HEADER + skip)
        }

        private fun readFully(source: RandomAccessSource, position: Long, length: Int): ByteArray {
            val buffer = ByteArray(length)
            var done = 0
            while (done < length) {
                val read = source.read(position + done, buffer, done, length - done)
                if (read <= 0) break
                done += read
            }
            return if (done == length) buffer else buffer.copyOf(done)
        }

        @Suppress("CyclomaticComplexMethod", "LongMethod")
        private fun readCentralDirectory(source: RandomAccessSource): List<ZipEntry> {
            val fileSize = source.size
            if (fileSize < END_RECORD) throw ZipException(ZipException.Reason.NOT_A_ZIP)
            // The end record is in the last 64 KiB + 22 bytes (its comment is at most 64 KiB).
            val tailLength = minOf(fileSize, (MAX_COMMENT + END_RECORD).toLong()).toInt()
            val tailStart = fileSize - tailLength
            val tail = readFully(source, tailStart, tailLength)
            val endIndex = lastSignature(tail) ?: throw ZipException(ZipException.Reason.NOT_A_ZIP)
            if (tail.size - endIndex < END_RECORD) throw ZipException(ZipException.Reason.TRUNCATED)
            var count = tail.u16(endIndex + 10).toLong()
            var directorySize = tail.u32(endIndex + 12)
            var directoryOffset = tail.u32(endIndex + 16)
            if (count == MAX_16.toLong() || directorySize == MAX_32 || directoryOffset == MAX_32) {
                // ZIP64: a locator right before the end record points to the ZIP64 end record.
                val locator = endIndex - ZIP64_LOCATOR
                if (locator < 0 || tail.u32(locator) != ZIP64_LOCATOR_SIGNATURE) {
                    throw ZipException(ZipException.Reason.CORRUPT, "ZIP64")
                }
                val record = readFully(source, tail.u64(locator + 8), ZIP64_END_RECORD)
                if (record.size != ZIP64_END_RECORD || record.u32(0) != ZIP64_END_SIGNATURE) {
                    throw ZipException(ZipException.Reason.CORRUPT, "ZIP64")
                }
                count = record.u64(32)
                directorySize = record.u64(40)
                directoryOffset = record.u64(48)
            }
            if (directoryOffset + directorySize > fileSize || directorySize > Int.MAX_VALUE) {
                throw ZipException(ZipException.Reason.TRUNCATED)
            }
            val directory = readFully(source, directoryOffset, directorySize.toInt())
            if (directory.size.toLong() != directorySize) throw ZipException(ZipException.Reason.TRUNCATED)
            val entries = ArrayList<ZipEntry>(minOf(count, MAX_RESERVED).toInt())
            var position = 0
            while (position + CENTRAL_HEADER <= directory.size && directory.u32(position) == CENTRAL_SIGNATURE) {
                val flags = directory.u16(position + 8)
                val method = directory.u16(position + 10)
                val crc = directory.u32(position + 16)
                var compressed = directory.u32(position + 20)
                var size = directory.u32(position + 24)
                val nameLength = directory.u16(position + 28)
                val extraLength = directory.u16(position + 30)
                val commentLength = directory.u16(position + 32)
                var offset = directory.u32(position + 42)
                val nameStart = position + CENTRAL_HEADER
                if (nameStart + nameLength + extraLength > directory.size) {
                    throw ZipException(ZipException.Reason.TRUNCATED)
                }
                val name = decodeName(directory.copyOfRange(nameStart, nameStart + nameLength))
                // ZIP64 extra field: the 8-byte values of the fields that are 0xFFFFFFFF, in this order.
                var extra = nameStart + nameLength
                val extraEnd = extra + extraLength
                while (extra + 4 <= extraEnd) {
                    val id = directory.u16(extra)
                    val length = directory.u16(extra + 2)
                    if (id == ZIP64_EXTRA) {
                        var field = extra + 4
                        if (size == MAX_32 && field + 8 <= extraEnd) {
                            size = directory.u64(field)
                            field += 8
                        }
                        if (compressed == MAX_32 && field + 8 <= extraEnd) {
                            compressed = directory.u64(field)
                            field += 8
                        }
                        if (offset == MAX_32 && field + 8 <= extraEnd) offset = directory.u64(field)
                    }
                    extra += 4 + length
                }
                entries += ZipEntry(
                    path = name,
                    compressedSize = compressed,
                    size = size,
                    method = method,
                    crc32 = crc,
                    localHeaderOffset = offset,
                    isEncrypted = flags and FLAG_ENCRYPTED != 0,
                )
                position = extraEnd + commentLength
            }
            return entries
        }

        private const val MAX_RESERVED = 1_000_000L

        /** UTF-8 names (flag bit 11, which Takeout sets); older tools wrote code page 437, read here as Latin-1. */
        private fun decodeName(bytes: ByteArray): String = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charsets.ISO_8859_1)
        }

        private fun lastSignature(data: ByteArray): Int? {
            var index = data.size - 4
            while (index >= 0) {
                if (data.u32(index) == END_SIGNATURE) return index
                index--
            }
            return null
        }
    }

    /** Streams one entry: the stored bytes or their inflated content, checked against size and CRC-32 at the end. */
    private class EntryStream(
        private val source: RandomAccessSource,
        private val entry: ZipEntry,
        private var position: Long,
    ) : InputStream() {
        private var remaining = entry.compressedSize
        private val inflater = if (entry.method == DEFLATED) Inflater(true) else null
        private val input = ByteArray(CHUNK_SIZE)
        private val crc = CRC32()
        private var produced = 0L
        private var finished = false
        private var checkCrc = true

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and BYTE
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (finished) return -1
            if (length == 0) return 0
            val count = if (inflater ==
                null
            ) {
                readStored(buffer, offset, length)
            } else {
                readDeflated(buffer, offset, length)
            }
            if (count < 0) {
                finish()
                return -1
            }
            crc.update(buffer, offset, count)
            produced += count
            return count
        }

        private fun readStored(buffer: ByteArray, offset: Int, length: Int): Int {
            if (remaining == 0L) return -1
            val read = source.read(position, buffer, offset, minOf(length.toLong(), remaining).toInt())
            if (read <= 0) throw ZipException(ZipException.Reason.TRUNCATED, entry.path)
            position += read
            remaining -= read
            return read
        }

        private fun readDeflated(buffer: ByteArray, offset: Int, length: Int): Int {
            val inflater = inflater ?: return -1
            while (true) {
                val count = try {
                    inflater.inflate(buffer, offset, length)
                } catch (e: DataFormatException) {
                    throw ZipException(ZipException.Reason.CORRUPT, entry.path).apply { initCause(e) }
                }
                if (count > 0) return count
                if (inflater.finished()) return -1
                if (inflater.needsDictionary()) throw ZipException(ZipException.Reason.CORRUPT, entry.path)
                if (!inflater.needsInput()) continue
                if (remaining == 0L) throw ZipException(ZipException.Reason.CORRUPT, entry.path)
                val read = source.read(position, input, 0, minOf(input.size.toLong(), remaining).toInt())
                if (read <= 0) throw ZipException(ZipException.Reason.TRUNCATED, entry.path)
                position += read
                remaining -= read
                inflater.setInput(input, 0, read)
            }
        }

        private fun finish() {
            finished = true
            if (produced != entry.size) throw ZipException(ZipException.Reason.CORRUPT, entry.path)
            if (checkCrc &&
                crc.value != entry.crc32
            ) {
                throw ZipException(ZipException.Reason.CHECKSUM_MISMATCH, entry.path)
            }
        }

        override fun skip(n: Long): Long {
            // Stored entries are skipped without reading (resumed uploads); the CRC is then not checked.
            if (inflater == null && n > 0) {
                val skipped = minOf(n, remaining)
                position += skipped
                remaining -= skipped
                produced += skipped
                checkCrc = false
                return skipped
            }
            return super.skip(n)
        }

        override fun close() {
            inflater?.end()
        }

        private companion object {
            const val CHUNK_SIZE = 64 * 1024
            const val BYTE = 0xFF
        }
    }
}

private const val BYTE_MASK = 0xFF
private const val BITS_PER_BYTE = 8

internal fun ByteArray.u16(at: Int): Int = (this[at].toInt() and BYTE_MASK) or
    ((this[at + 1].toInt() and BYTE_MASK) shl BITS_PER_BYTE)

internal fun ByteArray.u32(at: Int): Long = (0 until 4).fold(0L) { value, index ->
    value or ((this[at + index].toLong() and BYTE_MASK.toLong()) shl (BITS_PER_BYTE * index))
}

internal fun ByteArray.u64(at: Int): Long = (0 until 8).fold(0L) { value, index ->
    value or ((this[at + index].toLong() and BYTE_MASK.toLong()) shl (BITS_PER_BYTE * index))
}
