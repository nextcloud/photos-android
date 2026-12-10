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

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.util.Locale
import kotlin.math.abs

/** Reading JSON of exports as iOS's `JSONSerialization` does: numbers are not booleans, strings are not numbers. */
internal object ExportJson {
    private val json = Json { isLenient = false }

    fun parse(data: ByteArray): JsonElement? = runCatching {
        json.parseToJsonElement(data.decodeToString())
    }.getOrNull()

    fun obj(data: ByteArray): JsonObject? = parse(data) as? JsonObject

    /** A JSON number (not a boolean, not a string). */
    fun number(value: JsonElement?): Double? {
        val primitive = value as? JsonPrimitive ?: return null
        if (primitive.isString || primitive.booleanOrNull != null) return null
        return primitive.doubleOrNull?.takeIf { it.isFinite() }
    }

    fun string(value: JsonElement?): String? = (value as? JsonPrimitive)?.takeIf { it.isString }?.content

    fun isTrue(value: JsonElement?): Boolean = (value as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull == true

    fun long(value: JsonElement?): Long? {
        val primitive = value as? JsonPrimitive ?: return null
        if (primitive.isString || primitive.booleanOrNull != null) return null
        return primitive.longOrNull ?: primitive.doubleOrNull?.toLong()
    }
}

/**
 * Matches media files of a Google Takeout export to their JSON sidecars and reads them (as iOS
 * `GoogleTakeoutSidecars`). The same rules as the Photos server's `occ photos:import-takeout-metadata`: truncated
 * sidecar names, `(1)` copy suffixes after the extension, `.supplemental-metadata` (also cut short), edited copies
 * and Live Photo videos sharing the picture's sidecar.
 */
object GoogleTakeoutSidecars {
    /** Sidecars are small; anything bigger is not one. */
    const val MAX_SIDECAR_SIZE = 1L shl 20
    private const val SUPPLEMENTAL = "supplemental-metadata"
    private const val JSON_SUFFIX = ".json"

    /** Takeout cuts sidecar names longer than about 46 characters; the exact limit varied between exports. */
    private const val MIN_TRUNCATED_LENGTH = 40

    /** Suffixes Google Photos appends to edited copies, per language. */
    val editedSuffixes = listOf(
        "-edited", "-effects", "-smile", "-mix", "-bearbeitet", "-bewerkt", "-modifié", "-modificato", "-ha editado",
        "-editat", "-edytowane", "-編集済み",
    )
    private val livePhotoExtensions = listOf("HEIC", "heic", "JPG", "jpg", "JPEG", "jpeg")
    private val videoExtensions = setOf("mp4", "mov")
    private val copySuffix = Regex("(.+)(\\(\\d+\\))")

    /** Sidecar names of one folder, by copy suffix (`""`, `"(1)"` …) and by the name of the file they describe. */
    typealias Index = Map<String, Map<String, String>>

    fun isSidecarName(name: String): Boolean = name.lowercase(Locale.ROOT).endsWith(JSON_SUFFIX)

    fun index(names: Iterable<String>): Index {
        val sidecars = mutableMapOf<String, MutableMap<String, String>>()
        for (name in names) {
            if (!isSidecarName(name)) continue
            var described = name.dropLast(JSON_SUFFIX.length)
            var suffix = ""
            copySuffix.matchEntire(described)?.let {
                described = it.groupValues[1]
                suffix = it.groupValues[2]
            }
            // "IMG_1234.jpg.supplemental-metadata", possibly cut down to "IMG_1234.jpg.s".
            val dot = described.lastIndexOf('.')
            if (dot >= 0) {
                val tail = described.substring(dot + 1)
                if (tail.isNotEmpty() && SUPPLEMENTAL.startsWith(tail)) described = described.substring(0, dot)
            }
            sidecars.getOrPut(suffix) { mutableMapOf() }.putIfAbsent(described, name)
        }
        return sidecars
    }

    /** The name of the sidecar of a media file in the same folder, when there is one. */
    fun sidecar(mediaName: String, sidecars: Index): String? {
        val described = describedNames(mediaName)
        // Exact names first: a truncated name may be shared by several files.
        for ((name, suffix) in described) sidecars[suffix]?.get(name)?.let { return it }
        // Truncation may have cut off the copy suffix of the media name; the sidecar's suffix tells copies apart.
        val ordered = described.filter { it.second.isNotEmpty() } + described.filter { it.second.isEmpty() }
        for ((name, suffix) in ordered) shortenedSidecar(sidecars[suffix] ?: emptyMap(), name)?.let { return it }
        return null
    }

    /**
     * The names whose sidecar may describe a media file, most specific first, with their copy suffix. Copies have
     * the suffix in the media name (`IMG_1234(1).jpg`) but after the extension in the sidecar's name
     * (`IMG_1234.jpg(1).json`). Edited pictures and the videos of Live Photos share the original picture's sidecar.
     */
    internal fun describedNames(mediaName: String): List<Pair<String, String>> {
        val candidates = mutableListOf(mediaName to "")
        val extension = ImportNames.extension(mediaName)
        var base = ImportNames.base(mediaName)
        val dotExtension = if (extension.isEmpty()) "" else ".$extension"
        var suffix = ""
        copySuffix.matchEntire(base)?.let {
            base = it.groupValues[1]
            suffix = it.groupValues[2]
            candidates += (base + dotExtension) to suffix
        }
        editedSuffixes.firstOrNull { base.endsWith(it) }?.let {
            base = base.dropLast(it.length)
            candidates += (base + dotExtension) to suffix
        }
        if (extension.lowercase(Locale.ROOT) in videoExtensions) {
            livePhotoExtensions.forEach { candidates += "$base.$it" to suffix }
        }
        return candidates
    }

    private fun shortenedSidecar(sidecars: Map<String, String>, described: String): String? {
        // Counted in characters (Unicode scalars, as Swift's Characters for these names).
        val points = described.codePoints().toArray()
        var length = points.size - 1
        while (length >= MIN_TRUNCATED_LENGTH) {
            sidecars[String(points, 0, length)]?.let { return it }
            length--
        }
        // Some exports leave the extension out: "IMG_1234.json".
        val withoutExtension = ImportNames.base(described)
        return if (withoutExtension != described) sidecars[withoutExtension] else null
    }

    /** Reads a sidecar. Null when it holds neither a capture time, a position, a description nor a favourite. */
    fun parse(data: ByteArray): ImportMetadata? = read(data)?.first

    /** A sidecar's details, and whether the photo is in Google Photos' trash (`"trashed": true`, newer exports). */
    internal fun read(data: ByteArray): Pair<ImportMetadata?, Boolean>? {
        val json = ExportJson.obj(data) ?: return null
        val taken = (json["photoTakenTime"] as? JsonObject)?.let { timestamp(it["timestamp"]) }
        val position = coordinates(json["geoData"]) ?: coordinates(json["geoDataExif"])
        val caption = ExportJson.string(json["description"])?.trim()?.takeIf { it.isNotEmpty() }
        val metadata = ImportMetadata(
            takenAt = taken,
            latitude = position?.first,
            longitude = position?.second,
            altitude = position?.third,
            caption = caption,
            favorite = ExportJson.isTrue(json["favorited"]),
            hidden = ExportJson.isTrue(json["archived"]),
        )
        val empty = metadata.takenAt == null && !metadata.hasLocation && metadata.caption == null &&
            !metadata.favorite && !metadata.hidden
        return (if (empty) null else metadata) to ExportJson.isTrue(json["trashed"])
    }

    private fun timestamp(value: JsonElement?): Long? {
        val primitive = value as? JsonPrimitive ?: return null
        val number = if (primitive.isString) primitive.content.toLongOrNull() else ExportJson.long(primitive)
        return number?.takeIf { it > 0 }
    }

    /** Takeout writes 0.0 for both coordinates of media without a position. */
    private fun coordinates(value: JsonElement?): Triple<Double, Double, Double?>? {
        val geo = value as? JsonObject ?: return null
        val latitude = ExportJson.number(geo["latitude"]) ?: return null
        val longitude = ExportJson.number(geo["longitude"]) ?: return null
        if ((latitude == 0.0 && longitude == 0.0) || abs(latitude) > MAX_LATITUDE || abs(longitude) > MAX_LONGITUDE) {
            return null
        }
        return Triple(latitude, longitude, ExportJson.number(geo["altitude"])?.takeIf { it != 0.0 })
    }

    /**
     * The title of an album folder from its `metadata.json` (`{"title": "Trip to Lisbon", …}`; older exports wrap it
     * in `albumData`; the file's name is translated, `métadonnées.json`, `Metadaten.json`…).
     */
    fun albumTitle(data: ByteArray): String? {
        var json = ExportJson.obj(data) ?: return null
        (json["albumData"] as? JsonObject)?.let { json = it }
        if (json["photoTakenTime"] != null) return null
        return ExportJson.string(json["title"])?.trim()?.takeIf { it.isNotEmpty() }
    }

    internal const val MAX_LATITUDE = 90.0
    internal const val MAX_LONGITUDE = 180.0
}

/**
 * Google Takeout (Google Photos), as iOS `GoogleTakeoutExport`: year folders (`Photos from 2019`), album folders with
 * a `metadata.json` (its name translated), JSON sidecars next to the media ([GoogleTakeoutSidecars]), the trash
 * folder. A folder is Google's when it lies below the export's root folder (`Google Photos`, `Google Fotos`…) or when
 * a sidecar in it describes one of its photos.
 */
internal object GoogleTakeoutExport : ExportAdapter {
    override val source = ImportSourceKind.GOOGLE_PHOTOS

    /** Folders that are not albums although they are not year folders either. */
    private val plainFolders = setOf(
        "archive",
        "archiv",
        "archives",
        "archivio",
        "archivo",
        "archief",
        "failed videos",
    )

    /** The folder of the export that holds the others. */
    private val rootFolders = setOf("google photos", "google fotos", "google foto", "fotky google", "takeout")

    /** The export's trash; deleted photos are not imported. */
    private val trashFolders = setOf(
        "trash", "bin", "papierkorb", "corbeille", "papelera", "cestino", "prullenbak", "kosz", "lixeira", "lixo",
    )
    private val yearFolder = Regex("\\D*(19|20)\\d{2}")

    /** "Photos from 2019", "Fotos von 2019", "Photos de 2021": words and a year, nothing else. */
    fun isYearFolder(name: String): Boolean = yearFolder.matches(name)

    private fun isBelowRoot(folder: String): Boolean =
        folder.split('/').any { it.lowercase(Locale.ROOT) in rootFolders }

    @Suppress("CyclomaticComplexMethod", "LongMethod")
    override fun read(files: ExportFiles, unclaimed: List<Int>): ImportFindings {
        val found = ImportFindings()
        val index = mutableMapOf<String, Int>()
        val byFolder = unclaimed.groupBy { files.files[it].directory }
        for (folder in byFolder.keys.sorted()) {
            val positions = byFolder.getValue(folder)
            val folderName = folder.substringAfterLast('/')
            val media = positions.filter { ExportFiles.kind(files.files[it].name) != null }
            val jsons = positions.filter {
                GoogleTakeoutSidecars.isSidecarName(files.files[it].name) &&
                    files.files[it].size <= GoogleTakeoutSidecars.MAX_SIDECAR_SIZE
            }
            val names = jsons.map { files.files[it].name }
            val sidecars = GoogleTakeoutSidecars.index(names)
            val jsonByName = LinkedHashMap<String, Int>().apply {
                names.zip(jsons).forEach { putIfAbsent(it.first, it.second) }
            }
            val sidecarOf = LinkedHashMap<Int, Int>()
            for (position in media) {
                val name = GoogleTakeoutSidecars.sidecar(files.files[position].name, sidecars) ?: continue
                jsonByName[name]?.let { sidecarOf.putIfAbsent(position, it) }
            }
            if (!isBelowRoot(folder) && sidecarOf.isEmpty()) continue
            found.claimed += positions
            if (folderName.lowercase(Locale.ROOT) in trashFolders) {
                media.forEach { found.skip(ImportSkipReason.DELETED, files.files[it].name) }
                continue
            }
            if (media.isEmpty()) continue
            // An album folder: one that describes itself with a title, or any other folder that is not a year
            // folder, the export's root or a special folder.
            val lowercased = folderName.lowercase(Locale.ROOT)
            val isPlain = isYearFolder(folderName) || lowercased in plainFolders || lowercased in rootFolders
            val used = sidecarOf.values.toSet()
            var album: String? = null
            if (!isPlain) {
                album = jsons.asSequence().filter { it !in used }.mapNotNull { json ->
                    runCatching { files.data(files.files[json]) }.getOrNull()?.let(GoogleTakeoutSidecars::albumTitle)
                }.firstOrNull()
            }
            if (album == null && folder.isNotEmpty() && !isPlain) album = folderName
            album?.let { found.addAlbum(it, source) }
            for (position in media.sortedBy { files.files[it].name }) {
                val file = files.files[position]
                var metadata: ImportMetadata? = null
                val read = sidecarOf[position]?.let { sidecar ->
                    runCatching { files.data(files.files[sidecar]) }.getOrNull()?.let(GoogleTakeoutSidecars::read)
                }
                if (read != null) {
                    if (read.second) {
                        found.skip(ImportSkipReason.DELETED, file.name)
                        continue
                    }
                    metadata = read.first
                }
                val item = ImportItem(
                    file = file,
                    name = file.name,
                    size = file.size,
                    kind = ExportFiles.kind(file.name) ?: com.nextcloud.photos.core.model.MediaKind.IMAGE,
                    source = source,
                    metadata = metadata ?: ImportMetadata(),
                    albums = listOfNotNull(album),
                )
                if (found.add(item, index) && metadata == null) found.withoutDetails++
            }
        }
        return found
    }
}
