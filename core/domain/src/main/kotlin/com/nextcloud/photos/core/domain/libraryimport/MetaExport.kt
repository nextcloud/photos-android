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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.abs

/**
 * What Facebook's and Instagram's "Download your information" exports (JSON format) have in common (as iOS
 * `MetaExport`): index files name the media by a path relative to the export's root (`uri`), with
 * `creation_timestamp` (when it was posted, Unix seconds), a caption, and `media_metadata.photo_metadata.exif_data[]`
 * (capture time, position), and the text is UTF-8 whose bytes were written as `\u00XX` escapes.
 *
 * The index files changed names and folders over the years, but the media objects did not: the reader walks every
 * index file below the export's known folders and takes every object with a `uri` to a photo or video, with the post
 * or album around it. Messages are left out: their photos are mostly other people's.
 */
internal object MetaExport {
    enum class Flavor(val source: ImportSourceKind, val markers: Set<String>) {
        FACEBOOK(
            ImportSourceKind.FACEBOOK,
            setOf("your_facebook_activity", "your_activity_across_facebook", "photos_and_videos"),
        ),
        INSTAGRAM(ImportSourceKind.INSTAGRAM, setOf("your_instagram_activity")),
    }

    /** Folders with conversations: their photos are not the user's to import. */
    private val messageFolders = setOf(
        "messages",
        "inbox",
        "message_requests",
        "archived_threads",
        "filtered_threads",
        "e2ee_cutover",
    )

    /** Keys whose objects are not media of their own (a video's still, subtitles, other sizes of the same photo). */
    private val skippedKeys = setOf("thumbnail", "subtitles", "media_variants", "dubbing_info", "music_genre")
    private const val MAX_INDEX = 64L shl 20
    private const val DAY = 86_400L
    private const val LATIN1_MAX = 0xFF
    private const val ASCII_MAX = 0x7F

    /** How an index file's photos are labelled. */
    data class Label(val album: String?, val deleted: Boolean, val hidden: Boolean)

    /** The surroundings of a media object: the post or album it is in. */
    data class Context(
        val caption: String? = null,
        val posted: Long? = null,
        val album: String? = null,
        val latitude: Double? = null,
        val longitude: Double? = null,
        val hidden: Boolean = false,
    )

    /** A media object found in an index file. */
    data class Found(val uri: String, val metadata: ImportMetadata, val album: String?, val deleted: Boolean)

    /** Turns Meta's escaped UTF-8 (`CafÃ©`) back into text (`Café`). Text that is not of that kind stays as it is. */
    fun fixText(text: String): String {
        val bytes = ByteArray(text.length)
        var needsFix = false
        for ((index, char) in text.withIndex()) {
            if (char.code > LATIN1_MAX) return text
            if (char.code > ASCII_MAX) needsFix = true
            bytes[index] = char.code.toByte()
        }
        if (!needsFix) return text
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            text
        }
    }

    fun string(value: JsonElement?): String? =
        ExportJson.string(value)?.let(::fixText)?.trim()?.takeIf { it.isNotEmpty() }

    private fun number(value: JsonElement?): Double? {
        ExportJson.number(value)?.let { return it }
        return ExportJson.string(value)?.toDoubleOrNull()
    }

    /** A Unix time that can be a capture or posting time (Facebook writes nonsense such as `-62169958800`). */
    fun timestamp(value: JsonElement?, now: Long): Long? {
        val seconds = number(value) ?: return null
        return if (seconds > DAY && seconds < now + 2 * DAY) seconds.toLong() else null
    }

    private val exifFormat = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.ROOT)

    /** EXIF's `2023:10:07 16:52:20`, local time without an offset (Instagram's `date_time_original`). */
    private fun exifDate(value: JsonElement?, zone: ZoneId): Long? {
        val text = ExportJson.string(value) ?: return null
        return try {
            LocalDateTime.parse(text, exifFormat).atZone(zone).toEpochSecond()
        } catch (_: DateTimeParseException) {
            null
        }
    }

    fun validPosition(latitude: Double?, longitude: Double?): Pair<Double, Double>? {
        if (latitude == null || longitude == null || (latitude == 0.0 && longitude == 0.0)) return null
        if (abs(latitude) > GoogleTakeoutSidecars.MAX_LATITUDE ||
            abs(longitude) > GoogleTakeoutSidecars.MAX_LONGITUDE
        ) {
            return null
        }
        return latitude to longitude
    }

    /** The reading of index files: the flavour, the clock and the zone of EXIF times. */
    class Reader(val flavor: Flavor, val now: Long, val zone: ZoneId) {
        /**
         * The details of one media object: `exif_data` elements are merged (Instagram splits position and camera
         * data), the capture time wins over the posting time.
         */
        @Suppress("CyclomaticComplexMethod")
        fun metadata(obj: JsonObject, context: Context): ImportMetadata {
            val exif = LinkedHashMap<String, JsonElement>()
            (obj["media_metadata"] as? JsonObject)?.let { media ->
                for (key in listOf("photo_metadata", "video_metadata")) {
                    val part = media[key] as? JsonObject ?: continue
                    (part["exif_data"] as? JsonArray)?.forEach { element ->
                        (element as? JsonObject)?.forEach { (k, v) -> exif.putIfAbsent(k, v) }
                    }
                    // 2018–2019 exports: the values directly in `photo_metadata`.
                    part.filterKeys { it != "exif_data" }.forEach { (k, v) -> exif.putIfAbsent(k, v) }
                }
            }
            var takenAt: Long? = null
            var timeSource = TimeSource.CAPTURE
            val taken = timestamp(exif["taken_timestamp"], now)
            val original = exifDate(exif["date_time_original"], zone)
            val posted = timestamp(obj["creation_timestamp"], now) ?: context.posted
            when {
                taken != null -> takenAt = taken

                original != null -> takenAt = original

                posted != null -> {
                    takenAt = posted
                    timeSource = TimeSource.POSTED
                }
            }
            val position = validPosition(number(exif["latitude"]), number(exif["longitude"]))
                ?: validPosition(context.latitude, context.longitude)
            val caption = when (flavor) {
                // A photo's `title` is the album's name, not a caption.
                Flavor.FACEBOOK -> string(obj["description"]) ?: context.caption

                // A post with several photos has its caption on the post, a single photo on itself.
                Flavor.INSTAGRAM -> context.caption ?: string(obj["title"])
            }
            val width = number(exif["original_width"])
            val height = number(exif["original_height"])
            val size = if (width != null && height != null && width > 0 && height > 0) width to height else null
            return ImportMetadata(
                takenAt = takenAt,
                timeSource = timeSource,
                latitude = position?.first,
                longitude = position?.second,
                caption = caption,
                hidden = context.hidden,
                originalWidth = size?.first?.toInt(),
                originalHeight = size?.second?.toInt(),
            )
        }

        /** Walks an index file and collects its media objects; [ignored] gets the files that belong to them. */
        fun walk(
            value: JsonElement,
            context: Context,
            deleted: Boolean,
            found: MutableList<Found>,
            ignored: MutableList<String>,
        ) {
            if (value is JsonArray) {
                value.forEach { walk(it, context, deleted, found, ignored) }
                return
            }
            val obj = value as? JsonObject ?: return
            val uri = ExportJson.string(obj["uri"])
            if (uri != null && ExportFiles.kind(uri) != null) {
                found += Found(uri, metadata(obj, context), context.album, deleted)
                skippedKeys.forEach { key -> obj[key]?.let { references(it, ignored) } }
                return
            }
            var inner = context
            // A Facebook post: its text and place; an Instagram post with several photos: its caption and time.
            (obj["data"] as? JsonArray)?.let { data ->
                data.firstNotNullOfOrNull { (it as? JsonObject)?.let { entry -> string(entry["post"]) } }
                    ?.let { inner = inner.copy(caption = it) }
            }
            if (obj["media"] is JsonArray) string(obj["title"])?.let { inner = inner.copy(caption = it) }
            (timestamp(obj["creation_timestamp"], now) ?: timestamp(obj["timestamp"], now))?.let {
                inner = inner.copy(posted = it)
            }
            place(obj)?.let { inner = inner.copy(latitude = it.first, longitude = it.second) }
            for ((key, child) in obj) {
                if (key in skippedKeys) references(child, ignored) else walk(child, inner, deleted, found, ignored)
            }
        }
    }

    /** The place a Facebook post was checked in at (`attachments[].data[].place.coordinate`). */
    private fun place(post: JsonObject): Pair<Double, Double>? {
        for (attachment in post["attachments"] as? JsonArray ?: return null) {
            for (data in (attachment as? JsonObject)?.get("data") as? JsonArray ?: continue) {
                val coordinate = ((data as? JsonObject)?.get("place") as? JsonObject)?.get("coordinate") as? JsonObject
                    ?: continue
                validPosition(number(coordinate["latitude"]), number(coordinate["longitude"]))?.let { return it }
            }
        }
        return null
    }

    /** Every `uri` below a value (a video's still or subtitles: part of the export, not photos of their own). */
    private fun references(value: JsonElement, result: MutableList<String>) {
        when (value) {
            is JsonArray -> value.forEach { references(it, result) }

            is JsonObject -> {
                ExportJson.string(value["uri"])?.let { result += it }
                value.values.forEach { references(it, result) }
            }

            is JsonPrimitive -> Unit
        }
    }

    /** Whether a path lies below one of the flavour's marker folders, and the export's root (what comes before it). */
    fun root(path: String, flavor: Flavor): String? {
        val components = path.split('/').filter { it.isNotEmpty() }
        val index = components.indexOfFirst { it.lowercase(Locale.ROOT) in flavor.markers }
        return if (index < 0) null else components.take(index).joinToString("/")
    }

    private fun isInMessages(path: String): Boolean =
        path.split('/').any { it.lowercase(Locale.ROOT) in messageFolders }

    /**
     * A conversation folder of a Meta export (`messages/inbox/<thread>/photos`), recognised outside the export's own
     * folders too (the 2021–2022 Instagram export has none).
     */
    fun isConversation(path: String): Boolean {
        val components = path.lowercase(Locale.ROOT).split('/').filter { it.isNotEmpty() }.toSet()
        return "messages" in components && components.any { it in messageFolders && it != "messages" }
    }

    /**
     * Reads the index files of one flavour, given which of them it is responsible for and how each is labelled.
     *
     * @param describe for an index file's path below the root, the album its photos go to, whether they are deleted
     *   or hidden, or null when it is not an index of the user's own media
     */
    @Suppress("CyclomaticComplexMethod", "LongMethod", "NestedBlockDepth")
    fun read(
        files: ExportFiles,
        unclaimed: List<Int>,
        reader: Reader,
        roots: Set<String>,
        describe: (String, JsonObject?) -> Label?,
    ): ImportFindings {
        val found = ImportFindings()
        if (roots.isEmpty()) return found
        fun belongs(path: String): String? {
            for (root in roots) {
                if (root.isEmpty()) return path
                if (path.startsWith("$root/")) return path.substring(root.length + 1)
            }
            return null
        }
        val objects = mutableListOf<Found>()
        val ignored = mutableListOf<String>()
        val unclaimedSet = unclaimed.toSet()
        for (position in unclaimed) {
            val file = files.files[position]
            val relative = belongs(file.path) ?: continue
            if (file.pathExtension != "json" || isInMessages(relative) || file.size > MAX_INDEX) continue
            val json = runCatching { files.data(file, MAX_INDEX) }.getOrNull()?.let(ExportJson::parse)
            if (json == null) {
                found.claimed += position
                found.skip(ImportSkipReason.UNREADABLE_INDEX, file.name)
                continue
            }
            val label = describe(relative, json as? JsonObject) ?: continue
            found.claimed += position
            reader.walk(json, Context(album = label.album, hidden = label.hidden), label.deleted, objects, ignored)
        }
        for (uri in ignored) {
            files.file(uri)?.takeIf { it in unclaimedSet }?.let { found.claimed += it }
        }
        val source = reader.flavor.source
        val index = mutableMapOf<String, Int>()
        val used = mutableSetOf<Int>()
        for (obj in objects) {
            val position = files.file(obj.uri)
            if (position == null || (position !in unclaimedSet && position !in used)) {
                if (position == null && !obj.uri.startsWith("http")) {
                    val reason = if (obj.deleted) ImportSkipReason.DELETED else ImportSkipReason.MISSING_FILE
                    found.skip(reason, obj.uri.substringAfterLast('/'))
                }
                continue
            }
            val file = files.files[position]
            found.claimed += position
            if (obj.deleted) {
                if (used.add(position)) found.skip(ImportSkipReason.DELETED, file.name)
                continue
            }
            used += position
            val id = ImportItem.key(source, file.path, file.size, null)
            obj.album?.let { found.addAlbum(it, source) }
            val existing = index[id]
            if (existing != null) {
                // The same file named twice (an album's cover, a post that shows an album photo): one item, every
                // album.
                obj.album?.let { found.addAlbumTo(existing, it) }
                found.items[existing] =
                    found.items[existing].let { it.copy(metadata = it.metadata.merged(obj.metadata)) }
                continue
            }
            found.add(
                ImportItem(
                    file = file,
                    name = file.name,
                    size = file.size,
                    kind = ExportFiles.kind(file.name) ?: MediaKind.IMAGE,
                    source = source,
                    metadata = obj.metadata,
                    albums = listOfNotNull(obj.album),
                    id = id,
                ),
                index,
            )
        }
        // The rest below the export's folders: photos in messages are not the user's own; others (a media folder no
        // index names) are imported without details.
        for (position in unclaimed) {
            if (position in found.claimed) continue
            val file = files.files[position]
            // Only below the service's own folders: an export at the top of a ZIP has the root "", and other exports
            // chosen with it must stay alone.
            val relative = belongs(file.path) ?: continue
            if (root(file.path, reader.flavor) == null) continue
            val kind = ExportFiles.kind(file.name) ?: continue
            found.claimed += position
            if (isInMessages(relative)) {
                found.skip(ImportSkipReason.MESSAGES, file.name)
                continue
            }
            found.withoutDetails++
            found.add(
                ImportItem(
                    file = file,
                    name = file.name,
                    size = file.size,
                    kind = kind,
                    source = source,
                    id = ImportItem.key(source, file.path, file.size, null),
                ),
                index,
            )
        }
        return found
    }
}

/**
 * Facebook's "Download your information" in JSON format (as iOS `FacebookExport`): albums (`posts/album/<n>.json`,
 * named), posts with photos and videos (caption: the photo's description or the post's text; place: the post's
 * check-in), uncategorized photos, videos, stories. The posting time is used where the export kept no capture time.
 */
internal class FacebookExport(private val zone: ZoneId, private val now: Long) : ExportAdapter {
    override val source = ImportSourceKind.FACEBOOK

    override fun read(files: ExportFiles, unclaimed: List<Int>): ImportFindings {
        val flavor = MetaExport.Flavor.FACEBOOK
        // An export's root: the folder holding `your_facebook_activity` (or the older folders).
        val roots = unclaimed.mapNotNull { position ->
            files.files[position].takeIf { it.pathExtension == "json" }?.let { MetaExport.root(it.path, flavor) }
        }.toSet()
        val reader = MetaExport.Reader(flavor, now, zone)
        return MetaExport.read(files, unclaimed, reader, roots, ::describe)
    }

    companion object {
        private val ownMedia = listOf(
            "your_posts",
            "your_uncategorized_photos",
            "your_videos",
            "archived_stories",
            "your_stories",
            "profile_",
            "your_group",
        )

        fun describe(path: String, obj: JsonObject?): MetaExport.Label? {
            val components = path.lowercase(Locale.ROOT).split('/').filter { it.isNotEmpty() }
            val name = components.lastOrNull() ?: return null
            val folder = components.dropLast(1).lastOrNull().orEmpty()
            return when {
                folder == "album" -> MetaExport.Label(
                    MetaExport.string(obj?.get("name")),
                    deleted = false,
                    hidden = false,
                )

                name.startsWith("trash") || name.startsWith("recently_deleted") ->
                    MetaExport.Label(null, deleted = true, hidden = false)

                name.startsWith("archive") -> MetaExport.Label(null, deleted = false, hidden = true)

                // Posts, uncategorized photos, videos, stories, profile and cover photos, group posts.
                ownMedia.any { name.startsWith(it) } || "posts" in components || "stories" in components ->
                    MetaExport.Label(null, deleted = false, hidden = false)

                else -> null
            }
        }
    }
}

/**
 * Instagram's "Download your information" in JSON format (as iOS `InstagramExport`): posts (`posts_1.json`, caption
 * on the post when it has several photos), stories, reels, profile pictures, archived posts (to the archive),
 * recently deleted (left out), and the 2018–2020 `media.json` (`photos`/`videos`/`stories`/`profile` with `taken_at`
 * and `caption`).
 */
internal class InstagramExport(private val zone: ZoneId, private val now: Long) : ExportAdapter {
    override val source = ImportSourceKind.INSTAGRAM

    override fun read(files: ExportFiles, unclaimed: List<Int>): ImportFindings {
        val flavor = MetaExport.Flavor.INSTAGRAM
        val roots = mutableSetOf<String>()
        val legacy = mutableListOf<Int>()
        for (position in unclaimed) {
            val file = files.files[position]
            if (file.pathExtension != "json") continue
            val root = MetaExport.root(file.path, flavor)
            val name = file.name.lowercase(Locale.ROOT)
            when {
                root != null -> roots += root

                legacyIndex.matches(name) -> legacy += position

                // 2021–2022: `content/posts_1.json` at the root, no `your_instagram_activity`.
                file.directory.lowercase(Locale.ROOT).endsWith("content") && name.startsWith("posts_") ->
                    roots += file.directory.substringBeforeLast('/', "")
            }
        }
        val reader = MetaExport.Reader(flavor, now, zone)
        val found = MetaExport.read(files, unclaimed, reader, roots) { path, _ -> describe(path) }
        if (legacy.isNotEmpty()) readLegacy(files, unclaimed, legacy, found)
        return found
    }

    /** The 2018–2020 export: `media.json` (or `media-1.json`…) next to `photos/`, `videos/`, `stories/`, `profile/`. */
    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    private fun readLegacy(files: ExportFiles, unclaimed: List<Int>, indexes: List<Int>, found: ImportFindings) {
        val index = found.items.withIndex().associate { it.value.id to it.index }.toMutableMap()
        val available = unclaimed.toSet() - found.claimed
        for (position in indexes) {
            val file = files.files[position]
            val obj = runCatching { files.data(file, MAX_INDEX) }.getOrNull()?.let(ExportJson::obj)
            if (obj == null) {
                found.skip(ImportSkipReason.UNREADABLE_INDEX, file.name)
                continue
            }
            found.claimed += position
            val root = file.directory
            for ((key, album) in legacyKeys) {
                for (entry in obj[key] as? JsonArray ?: continue) {
                    val entryObject = entry as? JsonObject ?: continue
                    val path = ExportJson.string(entryObject["path"]) ?: continue
                    if (ExportFiles.kind(path) == null) continue
                    val reference = if (root.isEmpty()) path else "$root/$path"
                    val media = files.file(reference)
                    if (media == null || media !in available) {
                        if (media == null) found.skip(ImportSkipReason.MISSING_FILE, path.substringAfterLast('/'))
                        continue
                    }
                    found.claimed += media
                    val mediaFile = files.files[media]
                    val taken = ExportJson.string(entryObject["taken_at"])?.let(::legacyDate)
                    album?.let { found.addAlbum(it, source) }
                    found.add(
                        ImportItem(
                            file = mediaFile,
                            name = mediaFile.name,
                            size = mediaFile.size,
                            kind = ExportFiles.kind(mediaFile.name) ?: MediaKind.IMAGE,
                            source = source,
                            metadata = ImportMetadata(
                                takenAt = taken,
                                timeSource = if (taken != null) TimeSource.POSTED else TimeSource.CAPTURE,
                                caption = MetaExport.string(entryObject["caption"]),
                            ),
                            albums = listOfNotNull(album),
                            id = ImportItem.key(source, mediaFile.path, mediaFile.size, null),
                        ),
                        index,
                    )
                }
            }
        }
    }

    /** ISO 8601 with an offset, or without one in UTC. */
    private fun legacyDate(text: String): Long? = try {
        OffsetDateTime.parse(text).toEpochSecond()
    } catch (_: DateTimeParseException) {
        try {
            LocalDateTime.parse(text).toEpochSecond(ZoneOffset.UTC)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    companion object {
        /** Album names for the kinds of media Instagram keeps apart (not translated: albums on the server). */
        const val STORIES_ALBUM = "Instagram Stories"
        const val REELS_ALBUM = "Instagram Reels"
        const val PROFILE_ALBUM = "Instagram Profile Pictures"
        private const val MAX_INDEX = 64L shl 20
        private val legacyIndex = Regex("media(-\\d+)?\\.json")
        private val legacyKeys = listOf(
            "photos" to null,
            "videos" to null,
            "stories" to STORIES_ALBUM,
            "profile" to PROFILE_ALBUM,
        )

        fun describe(path: String): MetaExport.Label? {
            val components = path.lowercase(Locale.ROOT).split('/').filter { it.isNotEmpty() }
            val name = components.lastOrNull() ?: return null
            if ("content" !in components && "media" !in components && !name.startsWith("posts_")) return null
            return when {
                name.startsWith("recently_deleted") -> MetaExport.Label(null, deleted = true, hidden = false)

                name.startsWith("stories") -> MetaExport.Label(STORIES_ALBUM, deleted = false, hidden = false)

                name.startsWith("reels") || name.startsWith("igtv") ->
                    MetaExport.Label(REELS_ALBUM, deleted = false, hidden = false)

                name.startsWith("profile_photos") -> MetaExport.Label(PROFILE_ALBUM, deleted = false, hidden = false)

                name.startsWith("archived_posts") -> MetaExport.Label(null, deleted = false, hidden = true)

                name.startsWith("posts_") || name.startsWith("other_content") ->
                    MetaExport.Label(null, deleted = false, hidden = false)

                else -> null
            }
        }
    }
}
