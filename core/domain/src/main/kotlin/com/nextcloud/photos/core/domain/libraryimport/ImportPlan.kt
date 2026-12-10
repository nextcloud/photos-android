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
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Where photos come from (SPEC §7.18.9, as iOS §15.7 `ImportSourceKind`); [rawValue] as iOS writes it. */
enum class ImportSourceKind(val rawValue: String, val folderName: String) {
    // Folder names are not translated: they are folders on the server that every device and the web see.
    GOOGLE_PHOTOS("googlePhotos", "Google Photos"),
    ICLOUD_PHOTOS("iCloudPhotos", "iCloud Photos"),
    FACEBOOK("facebook", "Facebook"),
    INSTAGRAM("instagram", "Instagram"),
    FILES("files", "Imported"),
    ;

    /**
     * The service keeps reduced copies (smaller, re-encoded, metadata removed): a copy of a photo already in the
     * library is not the same file, so [ImportMatcher] looks for it by its capture time alone.
     */
    val keepsReducedCopies: Boolean get() = this == FACEBOOK || this == INSTAGRAM
}

/** How exact [ImportMetadata.takenAt] is. */
enum class TimeSource(val rank: Int) {
    /** The capture time to the second (a Takeout sidecar, EXIF data the service kept). */
    CAPTURE(2),

    /** The capture time to the minute (Apple's data export drops the seconds). */
    CAPTURE_MINUTE(1),

    /** When the photo was posted, not when it was taken (Facebook, Instagram without camera data). */
    POSTED(0),
}

/**
 * What an export says about a photo or video beyond the file itself (as iOS `ImportMetadata`).
 *
 * @param takenAt epoch seconds
 * @param caption the caption or description the user wrote
 * @param hidden hidden or archived in the service: goes to the archive (SPEC §7.13)
 * @param originalWidth pixel size before the service reduced the photo, when the export says it
 */
data class ImportMetadata(
    val takenAt: Long? = null,
    val timeSource: TimeSource = TimeSource.CAPTURE,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitude: Double? = null,
    val caption: String? = null,
    val favorite: Boolean = false,
    val hidden: Boolean = false,
    val originalWidth: Int? = null,
    val originalHeight: Int? = null,
) {
    val hasLocation: Boolean get() = latitude != null && longitude != null

    /** The time is when the photo was taken (not when it was posted). */
    val isCaptureTime: Boolean get() = takenAt != null && timeSource != TimeSource.POSTED

    /** Adds what [other] knows and this does not; the capture time wins over a posting time, seconds over minutes. */
    fun merged(other: ImportMetadata): ImportMetadata {
        var result = this
        val time = other.takenAt
        if (time != null && (takenAt == null || other.timeSource.rank > timeSource.rank)) {
            result = result.copy(takenAt = time, timeSource = other.timeSource)
        }
        if (!hasLocation && other.hasLocation) {
            result = result.copy(latitude = other.latitude, longitude = other.longitude, altitude = other.altitude)
        }
        if (caption == null) result = result.copy(caption = other.caption)
        result = result.copy(favorite = favorite || other.favorite, hidden = hidden || other.hidden)
        if (originalWidth == null) {
            result = result.copy(originalWidth = other.originalWidth, originalHeight = other.originalHeight)
        }
        return result
    }
}

/**
 * One photo or video to import.
 *
 * @param id stable across runs of the same export (source, name, size and capture time), for resuming
 * @param albums titles of the albums it is in
 * @param alsoIn other sources that had the same photo (it is imported once)
 */
data class ImportItem(
    val file: ExportFile,
    val name: String,
    val size: Long,
    val kind: MediaKind,
    val source: ImportSourceKind,
    val metadata: ImportMetadata = ImportMetadata(),
    val albums: List<String> = emptyList(),
    val id: String = key(source, name, size, metadata.takenAt),
    val alsoIn: Set<ImportSourceKind> = emptySet(),
) {
    val takenAt: Long? get() = metadata.takenAt

    companion object {
        fun key(source: ImportSourceKind, name: String, size: Long, takenAt: Long?): String =
            "${source.rawValue}|${name.lowercase(Locale.ROOT)}|$size|${takenAt?.toString() ?: "-"}"
    }
}

/** An album of an export, recreated as a Photos album. */
data class ImportAlbum(val title: String, val source: ImportSourceKind)

/** Why something in an export is not imported. The summary lists each reason with its count. */
enum class ImportSkipReason {
    /** In the service's trash ("Recently Deleted", "Trash", `trashed`, `deleted=yes`). */
    DELETED,

    /** Photos in conversations (Facebook and Instagram messages): mostly other people's. */
    MESSAGES,

    /** The export's index names a file that is in none of the chosen files (a ZIP part is missing). */
    MISSING_FILE,

    /** A file the Photos app cannot show (other than the export's own index files). */
    UNSUPPORTED_TYPE,

    /** An index file of the export could not be read. */
    UNREADABLE_INDEX,

    /** Apple's export lists photos without their files (Advanced Data Protection is on). */
    LISTED_WITHOUT_FILE,
}

/**
 * What the chosen exports hold, ready to import (as iOS `ImportPlan`).
 *
 * @param albums album titles in the order they first appear
 * @param skipped things that are not imported, by reason, with a few example names each ([skippedExamples])
 * @param duplicatesInExport copies of the same file within one export (a year folder and album folders), imported once
 * @param duplicatesAcrossSources the same photo in two of the chosen exports (Google and Apple), imported once
 * @param withoutDetails photos and videos the export has no details for (they keep the date in their own metadata)
 */
data class ImportPlan(
    val items: List<ImportItem>,
    val albums: List<ImportAlbum> = emptyList(),
    val skipped: Map<ImportSkipReason, Int> = emptyMap(),
    val skippedExamples: Map<ImportSkipReason, List<String>> = emptyMap(),
    val duplicatesInExport: Int = 0,
    val duplicatesAcrossSources: Int = 0,
    val withoutDetails: Int = 0,
) {
    /** Identifies the plan, for resuming (as iOS: SHA-256 of the sorted item ids, 12 bytes in hex). */
    val key: String by lazy {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(items.map { it.id }.sorted().joinToString("\n").toByteArray())
        digest.take(KEY_BYTES).joinToString("") { "%02x".format(it) }
    }

    val totalBytes: Long get() = items.sumOf { it.size }
    val photoCount: Int get() = items.count { it.kind == MediaKind.IMAGE }
    val videoCount: Int get() = items.count { it.kind == MediaKind.VIDEO }

    /** The sources in the plan, the biggest first. */
    val sources: List<Pair<ImportSourceKind, Int>>
        get() = items.groupingBy { it.source }.eachCount().toList()
            .sortedWith(compareByDescending<Pair<ImportSourceKind, Int>> { it.second }.thenBy { it.first.rawValue })

    /** The first and last capture year (posting times count too: they are the best date there is for those). */
    fun years(zone: ZoneId = ZoneId.systemDefault()): IntRange? {
        val years = items.mapNotNull { item -> item.takenAt?.let { Instant.ofEpochSecond(it).atZone(zone).year } }
        val first = years.minOrNull() ?: return null
        return first..years.max()
    }

    private companion object {
        const val KEY_BYTES = 12
    }
}

/** What one source adapter found in the files it recognised. */
internal class ImportFindings {
    val items = mutableListOf<ImportItem>()
    val albums = mutableListOf<ImportAlbum>()
    val skipped = mutableMapOf<ImportSkipReason, Int>()
    val skippedExamples = mutableMapOf<ImportSkipReason, MutableList<String>>()
    var duplicates = 0
    var withoutDetails = 0

    /** Files of the export the adapter read or imports; the next adapters leave them alone. */
    val claimed = mutableSetOf<Int>()

    fun skip(reason: ImportSkipReason, name: String, count: Int = 1) {
        skipped[reason] = (skipped[reason] ?: 0) + count
        val examples = skippedExamples.getOrPut(reason) { mutableListOf() }
        if (examples.size < MAX_EXAMPLES) examples += name
    }

    fun addAlbum(title: String, source: ImportSourceKind) {
        if (albums.none { it.title == title }) albums += ImportAlbum(title, source)
    }

    /**
     * Adds an item unless the same file (name, size, time) was added already; then only its albums and details are
     * added to the first one. Returns whether the item is new.
     */
    fun add(item: ImportItem, index: MutableMap<String, Int>): Boolean {
        val existing = index[item.id]
        if (existing != null) {
            duplicates++
            val first = items[existing]
            items[existing] = first.copy(
                albums = first.albums + item.albums.filter { it !in first.albums },
                metadata = first.metadata.merged(item.metadata),
            )
            return false
        }
        index[item.id] = items.size
        items += item
        return true
    }

    /** Adds [album] to the item at [position] (an album list naming a file found before). */
    fun addAlbumTo(position: Int, album: String): Boolean {
        val item = items[position]
        if (album in item.albums) return false
        items[position] = item.copy(albums = item.albums + album)
        return true
    }

    companion object {
        const val MAX_EXAMPLES = 5
    }
}

/** A source adapter: recognises the files of one service's export and turns them into items and albums. */
internal interface ExportAdapter {
    val source: ImportSourceKind

    /** Reads the files not claimed by an adapter before it. */
    fun read(files: ExportFiles, unclaimed: List<Int>): ImportFindings
}

/**
 * Builds the plan for what the user picked (as iOS `ImportPlanner`): every adapter looks at the files the ones before
 * it left (Meta's indexes name their media, so they go first; Apple's CSV files claim their folders; Google's sidecars
 * and folders next; any other photo is imported as a plain file). The same photo found in two exports is imported once.
 */
object ImportPlanner {
    @Suppress("LongMethod")
    fun plan(
        files: ExportFiles,
        zone: ZoneId = ZoneId.systemDefault(),
        now: Long = Instant.now().epochSecond,
    ): ImportPlan {
        val adapters = listOf(
            InstagramExport(zone, now),
            FacebookExport(zone, now),
            AppleICloudExport,
            GoogleTakeoutExport,
            PlainFilesExport,
        )
        val unclaimed = files.files.indices.toMutableList()
        val items = mutableListOf<ImportItem>()
        val albums = mutableListOf<ImportAlbum>()
        val skipped = mutableMapOf<ImportSkipReason, Int>()
        val examples = mutableMapOf<ImportSkipReason, List<String>>()
        var duplicates = 0
        var withoutDetails = 0
        for (adapter in adapters) {
            val found = adapter.read(files, unclaimed)
            if (found.claimed.isNotEmpty()) unclaimed.removeAll { it in found.claimed }
            items += found.items
            found.albums.filter { it !in albums }.forEach { albums += it }
            found.skipped.forEach { (reason, count) -> skipped[reason] = (skipped[reason] ?: 0) + count }
            found.skippedExamples.forEach { (reason, names) ->
                examples[reason] = ((examples[reason] ?: emptyList()) + names).take(ImportFindings.MAX_EXAMPLES)
            }
            duplicates += found.duplicates
            withoutDetails += found.withoutDetails
        }
        val (merged, mergedCount) = mergeAcrossSources(items)
        val sorted = merged.sortedWith(compareBy<ImportItem> { it.takenAt ?: Long.MIN_VALUE }.thenBy { it.id })
        return ImportPlan(
            items = sorted,
            albums = albums,
            skipped = skipped,
            skippedExamples = examples,
            duplicatesInExport = duplicates,
            duplicatesAcrossSources = mergedCount,
            withoutDetails = withoutDetails,
        )
    }

    private const val SECONDS_PER_MINUTE = 60

    /**
     * The same photo in two exports: the same name and size (Google keeps originals as Apple does), or the same kind,
     * size and capture second. Apple's times have no seconds, so there the minute must agree. The copy with the
     * better details is kept (a capture time to the second over one to the minute) and gets the albums, captions and
     * favourites of the others.
     */
    @Suppress("CyclomaticComplexMethod")
    internal fun mergeAcrossSources(items: List<ImportItem>): Pair<List<ImportItem>, Int> {
        val result = mutableListOf<ImportItem>()
        val byNameSize = mutableMapOf<String, Int>()
        val bySizeMinute = mutableMapOf<String, MutableList<Int>>()
        var merged = 0
        fun minute(time: Long) = Math.floorDiv(time, SECONDS_PER_MINUTE.toLong())
        for (item in items) {
            val nameKey = "${item.name.lowercase(Locale.ROOT)}|${item.size}"
            var existing = byNameSize[nameKey]?.takeIf { result[it].source != item.source }
            val time = item.takenAt
            if (existing == null && item.metadata.isCaptureTime && time != null) {
                existing = bySizeMinute["${item.kind}|${item.size}|${minute(time)}"]?.firstOrNull { index ->
                    val other = result[index]
                    val otherTime = other.takenAt
                    if (other.source == item.source || otherTime == null || !other.metadata.isCaptureTime) {
                        false
                    } else if (item.metadata.timeSource == TimeSource.CAPTURE &&
                        other.metadata.timeSource == TimeSource.CAPTURE
                    ) {
                        otherTime == time
                    } else {
                        true
                    }
                }
            }
            if (existing != null) {
                merged++
                var kept = result[existing]
                var other = item
                if (item.metadata.timeSource.rank > kept.metadata.timeSource.rank) {
                    kept = item
                    other = result[existing]
                }
                result[existing] = kept.copy(
                    metadata = kept.metadata.merged(other.metadata),
                    albums = kept.albums + other.albums.filter { it !in kept.albums },
                    alsoIn = (kept.alsoIn + other.source + other.alsoIn) - kept.source,
                )
                continue
            }
            val index = result.size
            result += item
            byNameSize[nameKey] = index
            if (item.metadata.isCaptureTime && time != null) {
                bySizeMinute.getOrPut("${item.kind}|${item.size}|${minute(time)}") { mutableListOf() } += index
            }
        }
        return result to merged
    }
}

/** Every photo or video no other adapter claimed: imported as it is, the date from its own metadata. */
internal object PlainFilesExport : ExportAdapter {
    override val source = ImportSourceKind.FILES

    override fun read(files: ExportFiles, unclaimed: List<Int>): ImportFindings {
        val found = ImportFindings()
        val index = mutableMapOf<String, Int>()
        for (position in unclaimed) {
            val file = files.files[position]
            if (file.name.startsWith(".") || "__MACOSX/" in file.path) continue
            val kind = ExportFiles.kind(file.name)
            if (MetaExport.isConversation(file.path) && kind != null) {
                found.skip(ImportSkipReason.MESSAGES, file.name)
                continue
            }
            if (kind == null) {
                if (file.pathExtension !in ExportFiles.documentExtensions) {
                    found.skip(ImportSkipReason.UNSUPPORTED_TYPE, file.name)
                }
                continue
            }
            found.claimed += position
            found.withoutDetails++
            found.add(ImportItem(file, file.name, file.size, kind, source), index)
        }
        return found
    }
}

/** How the chosen exports are imported (as iOS `ImportOptions`). */
data class ImportOptions(
    /** Server folder the files go to; it should be inside a timeline folder. */
    val destination: String,
    /** Files go into `<destination>/<source>/…` (`Google Photos`, `iCloud Photos`, `Facebook`…). */
    val folderPerSource: Boolean = true,
    /** Files go into `…/<year of capture>`. */
    val yearSubfolders: Boolean = true,
    /** Albums of the exports become Photos albums. */
    val createAlbums: Boolean = true,
    /** Captions become comments on the file (Nextcloud has no caption field of its own). */
    val captionsAsComments: Boolean = true,
    /** Favourites of the exports become favourites. */
    val favorites: Boolean = true,
    /** Capture time, position and caption go into photos that lack them (Facebook and Instagram remove them). */
    val addMissingMetadata: Boolean = true,
    /** Photos hidden or archived in the service go to the archive (SPEC §7.13). */
    val hiddenToArchive: Boolean = true,
) {
    /** The folder an item goes to. */
    fun folder(item: ImportItem, zone: ZoneId = ZoneId.systemDefault()): String {
        var base = if (destination.endsWith("/") && destination.length > 1) destination.dropLast(1) else destination
        if (base == "/") base = ""
        if (folderPerSource) base += "/" + item.source.folderName
        val date = item.takenAt
        if (yearSubfolders && date != null) base += "/" + Instant.ofEpochSecond(date).atZone(zone).year
        if (hiddenToArchive && item.metadata.hidden) base = ARCHIVE_FOLDER + base
        return base.ifEmpty { "/" }
    }

    companion object {
        /** The archive (SPEC §7.13): the same path below this folder. */
        const val ARCHIVE_FOLDER = "/.archive"

        /** Album names may not contain `/`. */
        fun albumName(title: String): String = title.replace("/", "-").trim().ifEmpty { "Imported" }
    }
}
