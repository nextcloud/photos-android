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

import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Apple's data export of iCloud Photos (privacy.apple.com, "Request a copy of your data"), as iOS
 * `AppleICloudExport`: ZIP parts named `iCloud Photos Part 1 of 72` (translated: `iCloud Fotos Teil 1 von 37`), each
 * with `Photos/` and its own `Photo Details.csv` (`-1`, `-2`… when long), `Recently Deleted/`, and in one of the
 * parts `Albums/` and `Memories/` with one CSV per album listing file names. Shared albums come as folders
 * (`iCloud Shared Albums/My Albums/<album>`), sometimes in ZIP files inside a part, without any details.
 *
 * `Photo Details.csv`: `imgName,fileChecksum,favorite,hidden,deleted,originalCreationDate,viewCount,importDate`, flags
 * `yes`/`no`, dates `Tuesday November 19,2024 8:31 AM GMT` (UTC, to the minute). Rows belong to the files of their
 * own folder: the camera's counter repeats, so a name alone does not identify a photo across parts.
 */
internal object AppleICloudExport : ExportAdapter {
    override val source = ImportSourceKind.ICLOUD_PHOTOS

    /** Album lists that are not albums of their own (favourites are imported as favourites). */
    private val favoriteLists = setOf(
        "favorites",
        "favourites",
        "favoriten",
        "favoris",
        "favoritos",
        "preferiti",
        "favorieten",
    )
    private const val MAX_CSV = 64L shl 20
    private val partFolder = Regex(".*\\D(\\d+)\\D+(\\d+)")
    private val renamedVideo = Regex("(.+)-\\d")

    data class Row(
        val name: String,
        val favorite: Boolean,
        val hidden: Boolean,
        val deleted: Boolean,
        val created: Long?,
    )

    /** A part's top folder: "iCloud Photos Part 1 of 72", "iCloud Fotos Teil 1 von 37", "iCloud-bilder Del 1 av 6". */
    fun isPartFolder(name: String): Boolean =
        name.lowercase(Locale.ROOT).startsWith("icloud") && partFolder.matches(name)

    private fun isSharedAlbumsFolder(name: String): Boolean =
        name.lowercase(Locale.ROOT).startsWith("icloud shared albums")

    private fun isApple(path: String): Boolean = path.split('/').any { isPartFolder(it) || isSharedAlbumsFolder(it) }

    private class Indexes {
        val detailsByFolder = mutableMapOf<String, MutableList<Row>>()
        val albumLists = mutableListOf<Pair<String, List<String>>>()
        val appleFolders = mutableSetOf<String>()
    }

    /** The CSV files first: they say which folders are Apple's. */
    private fun readIndexes(files: ExportFiles, unclaimed: List<Int>, found: ImportFindings): Indexes {
        val indexes = Indexes()
        for (position in unclaimed) {
            val file = files.files[position]
            val apple = isApple(file.path)
            if (file.pathExtension != "csv" || file.size > MAX_CSV) {
                if (apple) indexes.appleFolders += file.directory
                continue
            }
            val data = runCatching { files.data(file, MAX_CSV) }.getOrNull() ?: continue
            val rows = Csv.parse(String(data, Charsets.UTF_8))
            val header = rows.firstOrNull()?.map { it.lowercase(Locale.ROOT) }
            if (header == null) {
                if (apple) found.claimed += position
                continue
            }
            val folderName = file.directory.substringAfterLast('/').lowercase(Locale.ROOT)
            val dateColumn = header.indexOf("originalcreationdate")
            if (header.first() == "imgname" && dateColumn >= 0) {
                found.claimed += position
                indexes.appleFolders += file.directory
                indexes.detailsByFolder.getOrPut(file.directory) { mutableListOf() } +=
                    rows.drop(1).mapNotNull { row(it, header, dateColumn) }
            } else if (header.first() == "imgname" || (apple && header.size <= 2)) {
                // `Shared Library Details.csv`, album and memory lists.
                found.claimed += position
                if (folderName == "albums") {
                    val title = MetaExport.fixText(ImportNames.base(file.name))
                    val names = rows.drop(1).mapNotNull { it.firstOrNull()?.trim() }.filter { it.isNotEmpty() }
                    indexes.albumLists += title to names
                }
            }
        }
        return indexes
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod", "NestedBlockDepth")
    override fun read(files: ExportFiles, unclaimed: List<Int>): ImportFindings {
        val found = ImportFindings()
        val indexes = readIndexes(files, unclaimed, found)
        if (indexes.appleFolders.isEmpty()) return found
        // The media: every photo or video in an Apple folder, with its row of the details of that folder.
        val index = mutableMapOf<String, Int>()
        val byName = mutableMapOf<String, MutableList<Int>>()
        val unclaimedByFolder = unclaimed.filter { it !in found.claimed }.groupBy { files.files[it].directory }
        for (folder in unclaimedByFolder.keys.sorted()) {
            val components = folder.split('/')
            val inPart = components.any { isPartFolder(it) || isSharedAlbumsFolder(it) }
            if (folder !in indexes.appleFolders && !inPart) continue
            val folderName = folder.substringAfterLast('/')
            val deletedFolder = folderName.lowercase(Locale.ROOT) == "recently deleted"
            val sharedAlbum = if (components.any(::isSharedAlbumsFolder)) folderName else null
            val rows = mutableMapOf<String, Row>()
            indexes.detailsByFolder[folder].orEmpty().forEach { rows.putIfAbsent(it.name.lowercase(Locale.ROOT), it) }
            val matched = mutableSetOf<String>()
            for (position in unclaimedByFolder.getValue(folder).sortedBy { files.files[it].name }) {
                val file = files.files[position]
                found.claimed += position
                val kind = ExportFiles.kind(file.name)
                if (kind == null) {
                    if (file.pathExtension !in ExportFiles.documentExtensions) {
                        found.skip(ImportSkipReason.UNSUPPORTED_TYPE, file.name)
                    }
                    continue
                }
                if (deletedFolder) {
                    found.skip(ImportSkipReason.DELETED, file.name)
                    continue
                }
                val row = rowFor(file.name, rows)
                row?.let { matched += it.name.lowercase(Locale.ROOT) }
                if (row?.deleted == true) {
                    found.skip(ImportSkipReason.DELETED, file.name)
                    continue
                }
                val metadata = row?.let {
                    ImportMetadata(
                        takenAt = it.created,
                        timeSource = TimeSource.CAPTURE_MINUTE,
                        favorite = it.favorite,
                        hidden = it.hidden,
                    )
                } ?: ImportMetadata()
                sharedAlbum?.let { found.addAlbum(it, source) }
                val item = ImportItem(
                    file = file,
                    name = file.name,
                    size = file.size,
                    kind = kind,
                    source = source,
                    metadata = metadata,
                    albums = listOfNotNull(sharedAlbum),
                    id = ImportItem.key(source, file.path, file.size, null),
                )
                if (found.add(item, index)) {
                    if (row == null) found.withoutDetails++
                    byName.getOrPut(file.name.lowercase(Locale.ROOT)) { mutableListOf() } += found.items.size - 1
                }
            }
            // Rows without a file: with Advanced Data Protection on, the export lists the photos but leaves them out.
            indexes.detailsByFolder[folder].orEmpty()
                .filter { !it.deleted && it.name.lowercase(Locale.ROOT) !in matched }
                .forEach { found.skip(ImportSkipReason.LISTED_WITHOUT_FILE, it.name) }
        }
        // Rows of a details file whose folder has no media at all.
        for ((folder, rows) in indexes.detailsByFolder) {
            if (folder in unclaimedByFolder) continue
            rows.filter { !it.deleted }.forEach { found.skip(ImportSkipReason.LISTED_WITHOUT_FILE, it.name) }
        }
        // Albums: the lists name files, possibly of other parts.
        for ((title, names) in indexes.albumLists) {
            if (title.lowercase(Locale.ROOT) in favoriteLists) continue
            var any = false
            for (name in names) {
                for (position in byName[name.lowercase(Locale.ROOT)].orEmpty()) {
                    if (found.addAlbumTo(position, title)) any = true
                }
            }
            if (any) found.addAlbum(title, source)
        }
        return found
    }

    /**
     * The row of a file; a Live Photo's video renamed for a clash (`IMG_0861-1.MOV`) may be listed under its first
     * name.
     */
    private fun rowFor(name: String, rows: Map<String, Row>): Row? {
        rows[name.lowercase(Locale.ROOT)]?.let { return it }
        val extension = ImportNames.extension(name)
        val match = renamedVideo.matchEntire(ImportNames.base(name)) ?: return null
        return rows["${match.groupValues[1]}.$extension".lowercase(Locale.ROOT)]
    }

    private fun row(fields: List<String>, header: List<String>, dateColumn: Int): Row? {
        val name = fields.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        fun flag(column: String): Boolean {
            val index = header.indexOf(column)
            return index >= 0 && index < fields.size && fields[index].lowercase(Locale.ROOT) == "yes"
        }
        val created = if (dateColumn < fields.size) date(fields[dateColumn]) else null
        return Row(name, flag("favorite"), flag("hidden"), flag("deleted"), created)
    }

    private val dateFormats: List<DateTimeFormatter> = listOf(
        "EEEE MMMM d,yyyy h:mm a",
        "EEEE MMMM d, yyyy h:mm a",
        "MMMM d,yyyy h:mm a",
        "EEEE MMMM d,yyyy H:mm",
    ).map { DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(it).toFormatter(Locale.US) }
    private const val NARROW_SPACE = 0x202F.toChar()
    private val zoneSuffix = Regex("\\s+(GMT|UTC)$", RegexOption.IGNORE_CASE)

    /** `Tuesday November 19,2024 8:31 AM GMT`, in UTC; with or without the weekday and the space after the comma. */
    fun date(text: String): Long? {
        val trimmed = text.trim().replace(NARROW_SPACE, ' ')
        val zone = zoneSuffix.find(trimmed) ?: return null
        val local = trimmed.substring(0, zone.range.first)
        for (format in dateFormats) {
            try {
                return LocalDateTime.parse(local, format).toEpochSecond(ZoneOffset.UTC)
            } catch (_: DateTimeParseException) {
                // the next format
            }
        }
        return null
    }
}
