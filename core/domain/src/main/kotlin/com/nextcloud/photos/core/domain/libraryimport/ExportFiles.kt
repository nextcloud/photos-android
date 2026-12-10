/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
// Ported rule by rule from iOS (photos-apple) so the two read exports alike; kept in the same shape.
@file:Suppress(
    "LoopWithTooManyJumpStatements",
    "ComplexCondition",
    "ReturnCount",
    "NestedBlockDepth",
    "CyclomaticComplexMethod",
    "TooManyFunctions",
)

package com.nextcloud.photos.core.domain.libraryimport

import com.nextcloud.photos.core.model.MediaKind
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.UUID

/**
 * One file of an export.
 *
 * @param path path below the export's root (`Google Photos/Trip/IMG_1.jpg`), the same whichever ZIP part holds it
 * @param archive index into [ExportFiles.archives] for a file inside a ZIP part
 * @param location where a file of an unpacked export is (a document URI on Android, a path in tests)
 */
data class ExportFile(
    val path: String,
    val size: Long,
    val archive: Int? = null,
    val entry: ZipEntry? = null,
    val location: String? = null,
) {
    val name: String get() = path.substringAfterLast('/')
    val directory: String get() = if ('/' in path) path.substringBeforeLast('/') else ""

    /** The lowercased extension. */
    val pathExtension: String get() = ImportNames.extension(name).lowercase(Locale.ROOT)
}

/** What the user picked (SPEC §7.18.9, opened with the system's file picker). */
sealed interface ExportPick {
    /** A ZIP part, at [document] (a document URI) when it stays readable there. */
    data class Zip(val source: RandomAccessSource, val document: String? = null) : ExportPick

    /** An unpacked folder: its files with their paths below it; ZIP parts in it are opened with [openZip]. */
    class Folder(val name: String, val files: List<Listed>, val openZip: (Listed) -> RandomAccessSource) : ExportPick

    /** A single photo or index file picked on its own. */
    data class Single(val name: String, val size: Long, val location: String) : ExportPick

    /** A file of a folder: its path below the folder, its size and where it is. */
    data class Listed(val relativePath: String, val size: Long, val location: String)
}

/** Reads the files of unpacked exports (the content resolver on Android). */
fun interface ExportStorage {
    fun open(location: String): InputStream
}

/**
 * The files of one or more exports the user picked: unpacked folders, ZIP parts (read in place, never unpacked as a
 * whole), or folders holding them (as iOS `ExportFiles`). Exports from several services can be picked together; the
 * source adapters ([ImportPlanner]) tell them apart by their files.
 */
class ExportFiles(
    val archives: List<ZipReader> = emptyList(),
    val files: List<ExportFile>,
    private val storage: ExportStorage = ExportStorage { throw IOException("No storage") },
    /** ZIP files found inside ZIP parts (Apple puts its shared albums into one), unpacked here; see [close]. */
    val unpackedDirectory: File? = null,
) : Closeable {
    /** Files by their last path component, lowercased (for resolving the paths export indexes refer to). */
    private val byName: Map<String, List<Int>> =
        files.indices.groupBy { files[it].name.lowercase(Locale.ROOT) }

    /**
     * The file an export's index refers to (`your_facebook_activity/posts/media/Trip_123/456_n.jpg`,
     * `media/posts/202310/1801.jpg`). Such paths are relative to the export's root, which may lie below the folder
     * or ZIP the user picked. Links to the web (`https://…`) are not files; query strings are dropped.
     */
    fun file(reference: String): Int? {
        if (reference.startsWith("http://") || reference.startsWith("https://")) return null
        val path = reference.substringBefore('?').split('/').filter { it.isNotEmpty() }.joinToString("/")
        if (path.isEmpty()) return null
        val candidates = byName[path.substringAfterLast('/').lowercase(Locale.ROOT)] ?: return null
        val lowered = path.lowercase(Locale.ROOT)
        return candidates.firstOrNull { files[it].path.lowercase(Locale.ROOT) == lowered }
            ?: candidates.firstOrNull { files[it].path.lowercase(Locale.ROOT).endsWith("/$lowered") }
    }

    /** The content of a small file (indexes, sidecars); refuses files above [limit]. */
    fun data(file: ExportFile, limit: Long = ZipReader.DEFAULT_LIMIT): ByteArray {
        val archive = file.archive
        val entry = file.entry
        if (archive != null && entry != null) return archives[archive].data(entry, limit)
        val location = file.location
        if (location == null || file.size > limit) throw ZipException(ZipException.Reason.CORRUPT, file.path)
        return storage.open(location).use { it.readBytes() }
    }

    /** The content of any file of the export, as a stream. */
    fun open(file: ExportFile): InputStream {
        val archive = file.archive
        val entry = file.entry
        if (archive != null && entry != null) return archives[archive].open(entry)
        return storage.open(file.location ?: throw ZipException(ZipException.Reason.CORRUPT, file.path))
    }

    /** Closes the ZIP parts and removes what [open] unpacked. */
    override fun close() {
        archives.forEach { runCatching { it.close() } }
        unpackedDirectory?.deleteRecursively()
    }

    companion object {
        /** ZIPs inside ZIPs bigger than this are not unpacked (they would need that much space twice). */
        const val MAX_NESTED_ZIP = 8L shl 30

        /** Files of an export that describe it (indexes, web pages), not photos the import left out. */
        val documentExtensions = setOf(
            "json", "csv", "html", "htm", "txt", "css", "js", "md", "xml", "pdf", "vcf", "ics",
        )

        /**
         * Opens what the user picked: folders (searched for files and ZIP parts) and ZIP files.
         *
         * @param scratch where ZIP files found inside ZIP parts are unpacked (one level deep); without it they are
         *   left out
         */
        fun open(picks: List<ExportPick>, storage: ExportStorage, scratch: File? = null): ExportFiles {
            val builder = Builder()
            for (pick in picks) {
                when (pick) {
                    is ExportPick.Zip -> builder.addZip(ZipReader(pick.source, pick.document))

                    is ExportPick.Single -> builder.files += ExportFile(pick.name, pick.size, location = pick.location)

                    is ExportPick.Folder -> for (listed in pick.files) {
                        if (listed.relativePath.lowercase(Locale.ROOT).endsWith(".zip")) {
                            builder.addZip(ZipReader(pick.openZip(listed), listed.location))
                        } else {
                            val path = relativePath(pick.name + "/" + listed.relativePath)
                            builder.files += ExportFile(path, listed.size, location = listed.location)
                        }
                    }
                }
            }
            val unpacked = scratch?.takeIf {
                builder.nested.isNotEmpty()
            }?.let { File(it, "Nested-${UUID.randomUUID()}") }
            if (unpacked != null) {
                unpacked.mkdirs()
                for ((archive, entry) in builder.nested.toList()) {
                    if (entry.size > MAX_NESTED_ZIP) continue
                    val target = File(unpacked, "${UUID.randomUUID()}.zip")
                    builder.archives[archive].extract(entry, target)
                    // The inner ZIP's files count as being in the folder that held it.
                    val holder = entry.path.substringBeforeLast('/', "")
                    builder.addZip(ZipReader(FileSource(target)), if (holder.isEmpty()) "" else "$holder/")
                }
            }
            return ExportFiles(builder.archives, builder.files, storage, unpacked)
        }

        /** Strips everything up to `Takeout/` so the parts of a split Google export agree on the paths. */
        fun relativePath(path: String): String {
            val clean = path.split('/').filter { it.isNotEmpty() }
            val index = clean.indexOf("Takeout")
            return if (index >= 0) clean.drop(index + 1).joinToString("/") else clean.joinToString("/")
        }

        /** Photos and videos the server's Photos app shows; other files of an export (HTML, JSON, CSV) are left out. */
        fun kind(name: String): MediaKind? {
            val extension = ImportNames.extension(name)
            if (extension.isEmpty()) return null
            val mime = ImportNames.mimeType(extension)
            return when {
                mime.startsWith("image/") -> MediaKind.IMAGE
                mime.startsWith("video/") -> MediaKind.VIDEO
                else -> null
            }
        }
    }

    private class Builder {
        val archives = mutableListOf<ZipReader>()
        val files = mutableListOf<ExportFile>()
        val nested = mutableListOf<Pair<Int, ZipEntry>>()

        fun addZip(reader: ZipReader, prefix: String = "") {
            val index = archives.size
            archives += reader
            for (entry in reader.entries) {
                if (entry.isDirectory) continue
                if (entry.path.lowercase(Locale.ROOT).endsWith(".zip")) {
                    if (prefix.isEmpty()) nested += index to entry
                    continue
                }
                files += ExportFile(relativePath(prefix + entry.path), entry.size, index, entry)
            }
        }
    }
}

/** Names as iOS's `NSString` path functions see them, and the MIME types of uploads (as iOS `MimeTypes`). */
object ImportNames {
    /** `IMG.jpg` → `jpg`; no extension for `IMG` or `.hidden`. */
    fun extension(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot > 0 && dot < name.length - 1) name.substring(dot + 1) else ""
    }

    /** The name without its extension. */
    fun base(name: String): String {
        val extension = extension(name)
        return if (extension.isEmpty()) name else name.dropLast(extension.length + 1)
    }

    fun mimeType(extension: String): String = when (extension.lowercase(Locale.ROOT)) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "heic" -> "image/heic"
        "heif" -> "image/heif"
        "webp" -> "image/webp"
        "avif" -> "image/avif"
        "gif" -> "image/gif"
        "tif", "tiff" -> "image/tiff"
        "dng", "cr2", "cr3", "nef", "arw", "raf", "orf", "rw2" -> "image/x-dcraw"
        "mp4" -> "video/mp4"
        "mov" -> "video/quicktime"
        "m4v" -> "video/x-m4v"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        else -> "application/octet-stream"
    }
}

/** A small CSV reader (RFC 4180: quoted fields with commas, doubled quotes and line breaks), as iOS `CSV`. */
object Csv {
    private const val BOM = 0xFEFF.toChar()

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    fun parse(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var index = 0
        while (index < text.length) {
            val char = text[index++]
            if (quoted) {
                if (char == '"') {
                    if (index < text.length && text[index] == '"') {
                        field.append('"')
                        index++
                    } else {
                        quoted = false
                    }
                } else {
                    field.append(char)
                }
                continue
            }
            when {
                char == '"' && field.isEmpty() -> quoted = true

                char == ',' -> {
                    row += field.toString()
                    field.clear()
                }

                char == '\r' -> Unit

                char == '\n' -> {
                    row += field.toString()
                    field.clear()
                    if (row != listOf("")) rows += row
                    row = mutableListOf()
                }

                char == BOM && field.isEmpty() && row.isEmpty() && rows.isEmpty() -> Unit

                else -> field.append(char)
            }
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row += field.toString()
            rows += row
        }
        return rows
    }
}
