/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.cardimport

import com.nextcloud.photos.core.domain.backup.BackupMatcher
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.ServerMediaFile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * A photo or video on a memory card, a camera or a drive (SPEC §7.18.9, as iOS §15.2 `CardItem`).
 *
 * @param id stable for the card: the document's address on it
 * @param folder the folder on the card (`DCIM/100CANON`): RAW and JPEG of one shot are paired within a folder
 * @param capturedAt the capture time the camera wrote (EXIF), else the file's date; epoch seconds
 */
data class CardItem(
    val id: String,
    val name: String,
    val folder: String,
    val size: Long,
    val capturedAt: Long?,
    val kind: MediaKind,
) {
    val isRaw: Boolean get() = BackupMatcher.isRaw(name)

    /** The name without extension, for pairing (`IMG_0042`). */
    val stem: String get() = name.substringBeforeLast('.')

    companion object {
        private val mediaExtensions = setOf(
            "jpg", "jpeg", "heic", "heif", "hif", "png", "tif", "tiff", "webp", "avif", "gif",
            "mov", "mp4", "m4v", "mts", "m2ts", "avi", "insv", "insp", "360",
        )
        private val videoExtensions = setOf("mov", "mp4", "m4v", "mts", "m2ts", "avi", "insv", "360")

        private fun extension(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

        /** Files a card import takes: photos, RAW and videos; not the camera's own files (`.THM`, `.XMP`, `.CTG`…). */
        fun isMedia(name: String): Boolean =
            !name.startsWith(".") && (BackupMatcher.isRaw(name) || extension(name) in mediaExtensions)

        fun kindOf(name: String): MediaKind =
            if (extension(name) in videoExtensions) MediaKind.VIDEO else MediaKind.IMAGE
    }
}

/**
 * The files of one shot that go together: RAW + JPEG (+ HEIF) of the same name in the same folder. Selected, skipped
 * and filed into a folder as one, so the pair is never split across days or left half imported (as iOS `CardGroup`).
 */
data class CardGroup(val items: List<CardItem>) {
    val id: String get() = items.first().id

    /** The earliest capture time of the group: its folder is chosen by it. */
    val capturedAt: Long? get() = items.mapNotNull { it.capturedAt }.minOrNull()

    /** The file shown: the JPEG/HEIF of a pair (RAW previews are slow), else the first. */
    val leader: CardItem get() = items.firstOrNull { !it.isRaw && it.kind == MediaKind.IMAGE } ?: items.first()

    val hasRaw: Boolean get() = items.any { it.isRaw }
    val size: Long get() = items.sumOf { it.size }

    companion object {
        /** Groups by folder and name (case-insensitive), newest shot first. */
        fun groups(items: List<CardItem>): List<CardGroup> {
            val byKey = LinkedHashMap<String, MutableList<CardItem>>()
            for (item in items) {
                val key = item.folder.lowercase(Locale.ROOT) + "/" + item.stem.lowercase(Locale.ROOT)
                byKey.getOrPut(key) { mutableListOf() } += item
            }
            return byKey.values
                .map { members -> CardGroup(members.sortedWith(compareBy({ it.isRaw }, { it.name }))) }
                .sortedByDescending { it.capturedAt ?: Long.MIN_VALUE }
        }
    }
}

/**
 * Where imported files go: a folder pattern with date parts, such as `/Photos/{yyyy}/{yyyy-MM-dd}` (as iOS
 * `DestinationPattern`). Date parts are any combination of `y M d` and `- _ .` and spaces; `{camera}` is the camera's
 * name.
 */
data class DestinationPattern(val pattern: String) {
    /**
     * The folder for a shot of [date] (epoch seconds; null: [unknownDate]) in [zone], with [camera] for `{camera}`
     * ([cameraFallback] without one). Always starts with "/"; `..` and empty parts are dropped, and a `/` in a value
     * cannot make a new folder level.
     */
    fun folder(
        date: Long?,
        camera: String? = null,
        zone: ZoneId = ZoneId.systemDefault(),
        unknownDate: String = UNKNOWN_DATE,
        cameraFallback: String = CAMERA,
    ): String {
        val result = StringBuilder()
        var rest = pattern
        var open = rest.indexOf('{')
        var close = if (open < 0) -1 else rest.indexOf('}', open)
        while (close >= 0) {
            result.append(rest, 0, open)
            val token = rest.substring(open + 1, close)
            result.append(value(token, date, camera, zone, unknownDate, cameraFallback))
            rest = rest.substring(close + 1)
            open = rest.indexOf('{')
            close = if (open < 0) -1 else rest.indexOf('}', open)
        }
        result.append(rest)
        val parts = result.split('/').map { it.trim() }.filter { it.isNotEmpty() && it != ".." && it != "." }
        return "/" + parts.joinToString("/")
    }

    /** The pattern can be used: it names a folder below the root and its braces are known parts. */
    val isValid: Boolean
        get() {
            val sample = folder(0, "X", ZoneId.of("UTC"))
            return sample != "/" && '{' !in sample && '}' !in sample
        }

    @Suppress("LongParameterList")
    private fun value(
        token: String,
        date: Long?,
        camera: String?,
        zone: ZoneId,
        unknownDate: String,
        cameraFallback: String,
    ): String {
        if (token.equals("camera", ignoreCase = true)) {
            return camera.orEmpty().replace('/', '-').trim().ifEmpty { cameraFallback }
        }
        if (token.isEmpty() || token.any { it !in DATE_CHARACTERS }) return "{$token}"
        if (date == null) return unknownDate
        val quoted = token.replace(Regex("[-_. ]+")) { "'${it.value}'" }
        return DateTimeFormatter.ofPattern(quoted, Locale.US).withZone(zone).format(Instant.ofEpochSecond(date))
    }

    companion object {
        val DEFAULT = DestinationPattern("/Photos/{yyyy}/{yyyy-MM-dd}")

        /** Patterns to choose from (as iOS). */
        val SUGGESTIONS = listOf(
            "/Photos/{yyyy}/{yyyy-MM-dd}",
            "/Photos/{yyyy}/{MM}",
            "/Photos/{yyyy-MM-dd}",
            "/Photos/{yyyy}/{yyyy-MM-dd} {camera}",
            "/Photos/Imports/{yyyy-MM-dd}",
        )
        private const val DATE_CHARACTERS = "yMd-_. "
        private const val UNKNOWN_DATE = "Unknown date"
        private const val CAMERA = "Camera"
    }
}

/**
 * What earlier imports found on the server, so "New items only" knows a card's files without asking the server again
 * (as iOS `CardImportLedger`). Kept per account; a file is known by name, size and capture second.
 */
data class CardImportLedger(val entries: Map<String, String> = emptyMap()) {
    operator fun contains(item: CardItem): Boolean = key(item) in entries

    fun recorded(items: List<CardItem>, path: String = ""): CardImportLedger =
        CardImportLedger(entries + items.filter { it !in this }.associate { key(it) to path })

    fun encode(): String =
        Json.encodeToString(JsonObject.serializer(), JsonObject(entries.mapValues { JsonPrimitive(it.value) }))

    companion object {
        fun key(item: CardItem): String =
            "${item.name.lowercase(Locale.ROOT)}|${item.size}|${item.capturedAt ?: Long.MIN_VALUE}"

        /** A ledger read back; an unreadable file is an empty ledger. */
        fun decode(text: String): CardImportLedger = runCatching {
            val json = Json.parseToJsonElement(text) as JsonObject
            CardImportLedger(
                json.mapNotNull { (key, value) -> value.jsonPrimitive.contentOrNull?.let { key to it } }.toMap(),
            )
        }.getOrDefault(CardImportLedger())
    }
}

/** Which files of a card are on the server already (as iOS `CardImporter.alreadyImported`), pure. */
object CardMatching {
    private const val DAY = 24 * 3600L
    private const val WINDOW_ITEMS = 300
    private const val HOUR = 3600L

    /** The seconds around a window's capture times a server search covers. */
    const val MARGIN = 2L

    /** Items in windows whose capture times lie within a day, so one server search covers a window (≤ 300 items). */
    fun windows(items: List<CardItem>): List<List<CardItem>> {
        val windows = mutableListOf<List<CardItem>>()
        var current = mutableListOf<CardItem>()
        var start: Long? = null
        for (item in items.sortedBy { it.capturedAt ?: Long.MIN_VALUE }) {
            val date = item.capturedAt
            val first = start
            val sameDay = first != null && date != null && date - first <= DAY
            if (sameDay && current.size < WINDOW_ITEMS) {
                current += item
                continue
            }
            if (current.isNotEmpty()) windows += current
            current = mutableListOf(item)
            start = date
        }
        if (current.isNotEmpty()) windows += current
        return windows
    }

    /**
     * [item] is one of [candidates] (server files of its time): the same kind, size and RAW-ness with a time equal to
     * its capture time (± [BackupMatcher.TOLERANCE_SECONDS]) or the same name, or the same bytes under another name
     * read in another time zone (whole hours apart, at most 14: cameras write local time without an offset).
     */
    fun isOnServer(item: CardItem, candidates: List<ServerMediaFile>): Boolean {
        val date = item.capturedAt
        return candidates.any { file ->
            val video = item.kind == MediaKind.VIDEO
            if (file.size != item.size || file.video != video || BackupMatcher.isRaw(file.name) != item.isRaw) {
                return@any false
            }
            val times = listOfNotNull(file.originalDateTime, file.lastModified)
            val sameName = file.name.equals(item.name, ignoreCase = true)
            val sameTime = date != null && times.any { abs(it - date) < BackupMatcher.TOLERANCE_SECONDS }
            val shifted = date != null && file.originalDateTime?.let { inAnotherZone(it, date) } == true
            sameName || sameTime || shifted
        }
    }

    private fun inAnotherZone(server: Long, card: Long): Boolean {
        val difference = abs(server - card).toDouble().roundToLong()
        return difference != 0L && difference <= BackupMatcher.MAX_SHIFT_HOURS * HOUR && difference % HOUR == 0L
    }
}
