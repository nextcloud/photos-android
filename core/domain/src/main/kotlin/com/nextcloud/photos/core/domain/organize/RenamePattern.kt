/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.organize

import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/**
 * A photo to rename: its file name, the folder it is in, the wall-clock time it was taken ([wallClock], epoch seconds
 * read as UTC: `PhotoCapture.wallClock`), when it was taken ([instant], for the counter's order), and the words the
 * pattern can use. [country] is the country's name in the user's language.
 */
data class RenameItem(
    val fileId: Long,
    val name: String,
    val directory: String,
    val instant: Long,
    val wallClock: Long,
    val place: String? = null,
    val country: String? = null,
    val camera: String? = null,
)

/**
 * File names from a pattern (SPEC §7.16, as iOS `RenamePattern`, §16.4.2): `{date} {place} {counter}` →
 * `2024-06-14 Rome 001.jpg`.
 *
 * Tokens: `{name}` (the name without extension), `{date}` (yyyy-MM-dd), `{time}` (HH-mm-ss), `{year}`, `{month}`,
 * `{day}`, `{hour}`, `{minute}`, `{second}`, `{place}`, `{country}`, `{camera}`, `{counter}` and `{counter:N}` (N
 * digits, zero-padded; default 3). Times are the wall-clock times the photos show, as in the camera's own file names.
 * The extension stays. Unknown tokens stay as they are typed, so a typo is visible in the preview.
 */
data class RenamePattern(val pattern: String, val start: Int = 1) {
    /**
     * The new names by file id. The counter follows the capture time (oldest first); names are unique within the batch
     * and against [existing] (other files' names in the same folders, by folder), with " (2)" etc.
     */
    fun names(items: List<RenameItem>, existing: Map<String, Set<String>> = emptyMap()): Map<Long, String> {
        val ordered = items.withIndex().sortedWith(compareBy({ it.value.instant }, { it.index }))
        val counters = ordered.withIndex().associate { (position, entry) -> entry.value.fileId to start + position }
        val taken = existing.mapValues { (_, names) -> names.map { it.lowercase(Locale.ROOT) }.toMutableSet() }
            .toMutableMap()
        // A file keeps its own name free: renaming a file to the name it has is no collision.
        for (item in items) taken[item.directory]?.remove(item.name.lowercase(Locale.ROOT))
        val result = LinkedHashMap<Long, String>()
        for (item in items) {
            val base = render(item, counters[item.fileId] ?: start)
            val extension = extension(item.name)
            val inFolder = taken.getOrPut(item.directory) { mutableSetOf() }
            var candidate = join(base, extension)
            var suffix = 2
            while (candidate.lowercase(Locale.ROOT) in inFolder) {
                candidate = join("$base ($suffix)", extension)
                suffix++
            }
            inFolder += candidate.lowercase(Locale.ROOT)
            result[item.fileId] = candidate
        }
        return result
    }

    /** The name without extension for one photo. */
    fun render(item: RenameItem, counter: Int): String {
        val time = LocalDateTime.ofEpochSecond(item.wallClock, 0, ZoneOffset.UTC)
        val year = "%04d".format(Locale.ROOT, time.year)
        val values = mapOf(
            "name" to baseName(item.name),
            "year" to year,
            "month" to two(time.monthValue),
            "day" to two(time.dayOfMonth),
            "hour" to two(time.hour),
            "minute" to two(time.minute),
            "second" to two(time.second),
            "date" to "$year-${two(time.monthValue)}-${two(time.dayOfMonth)}",
            "time" to "${two(time.hour)}-${two(time.minute)}-${two(time.second)}",
            "place" to item.place.orEmpty(),
            "country" to item.country.orEmpty(),
            "camera" to item.camera.orEmpty(),
            "counter" to "%03d".format(Locale.ROOT, counter),
        )
        val output = StringBuilder()
        var index = 0
        while (index < pattern.length) {
            val open = pattern.indexOf('{', index)
            val close = if (open < 0) -1 else pattern.indexOf('}', open)
            if (close < 0) {
                // No (closed) token left: the rest stays as typed.
                output.append(pattern, index, pattern.length)
                index = pattern.length
            } else {
                output.append(pattern, index, open)
                val token = pattern.substring(open + 1, close)
                output.append(value(token, values, counter) ?: pattern.substring(open, close + 1))
                index = close + 1
            }
        }
        return sanitized(output.toString(), fallback = baseName(item.name))
    }

    /** A token's text: `{counter:N}` with N digits, a known token, or null for an unknown one. */
    private fun value(token: String, values: Map<String, String>, counter: Int): String? {
        val digits = token.removePrefix(COUNTER_PREFIX).toIntOrNull()
        return when {
            token.startsWith(COUNTER_PREFIX) && digits != null && digits in COUNTER_DIGITS ->
                "%0${digits}d".format(Locale.ROOT, counter)

            else -> values[token.lowercase(Locale.ROOT)]
        }
    }

    companion object {
        /** The tokens offered as buttons, in iOS's order. */
        val TOKENS = listOf("{date}", "{time}", "{place}", "{counter}", "{name}", "{camera}", "{country}", "{year}")

        const val DEFAULT = "{date} {place} {counter}"
        const val MAX_START = 99_999
        private const val COUNTER_PREFIX = "counter:"
        private val COUNTER_DIGITS = 1..9
        private const val MAX_LENGTH = 200

        /** Characters Nextcloud or other systems do not take in a file name. */
        private val forbidden = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|', '\n', '\r', '\t')
        private val spaces = Regex(" {2,}")
        private val trimmed = charArrayOf('.', '-', '_', ' ', '\t')

        /** A name the server takes: forbidden characters become "-", spaces collapse, no spaces or dots at the ends. */
        fun sanitized(name: String, fallback: String): String {
            val cleaned = name.map { if (it in forbidden) '-' else it }.joinToString("")
                .replace(spaces, " ")
                .trim { it.isWhitespace() || it in trimmed }
            return cleaned.ifEmpty { fallback }.take(MAX_LENGTH)
        }

        fun extension(name: String): String = name.substringAfterLast('.', "").takeIf {
            name.lastIndexOf('.') > 0
        }.orEmpty()

        fun baseName(name: String): String = if (extension(name).isEmpty()) name else name.substringBeforeLast('.')

        fun join(base: String, extension: String): String = if (extension.isEmpty()) base else "$base.$extension"

        private fun two(value: Int) = "%02d".format(Locale.ROOT, value)
    }
}
