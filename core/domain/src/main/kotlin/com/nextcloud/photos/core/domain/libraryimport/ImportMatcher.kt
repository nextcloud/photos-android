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

import com.nextcloud.photos.core.domain.backup.BackupMatcher
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.ServerMediaFile
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Whether a photo of an export is already on the server (SPEC §7.18.9, as iOS §15.7 `ImportMatcher`, "Nothing
 * twice"). The backup's rules first (iOS `BackupMatcher`: capture second and size, or capture second and name, or
 * whole hours apart with the name), then what exports need beyond them:
 *
 * 1. the same name and size: the file itself, whatever its time says;
 * 2. a capture time to the minute only (Apple's export): the same kind within the minute, with the same size or the
 *    same name (also whole hours apart with the same name, for times read without an offset);
 * 3. a reduced copy (Facebook, Instagram keep smaller, re-encoded copies without most metadata): the capture time the
 *    service kept is the second of exactly one photo of that kind on the server, and its proportions agree when the
 *    export knows the original's size. Only for a capture time, never for a posting time.
 */
object ImportMatcher {
    /** Why an item counts as on the server; [rawValue] as iOS writes it. */
    enum class Rule(val rawValue: String) {
        BACKUP_RULES("backupRules"),
        NAME_AND_SIZE("nameAndSize"),
        SAME_MINUTE("sameMinute"),
        REDUCED_COPY("reducedCopy"),
    }

    private const val TOLERANCE = BackupMatcher.TOLERANCE_SECONDS
    private const val MAX_HOURS = BackupMatcher.MAX_SHIFT_HOURS
    private const val HOUR = 3600L
    private const val MINUTE = 60L
    private const val MINUTE_MARGIN = 90L
    private const val SECOND_MARGIN = 2L
    private const val RATIO_TOLERANCE = 0.02

    /** The name iOS gives edited copies (`BackupNaming.editedSuffix`). */
    private const val EDITED_SUFFIX = " (edited)"
    private val editedName = Regex("(^|[^A-Za-z])[A-Za-z]{3}_E\\d+")
    private val copyName = Regex("(.+) \\(\\d+\\)")
    private val digits = Regex("\\d+")

    /** The window around a capture time in which server files are looked for. */
    fun margin(metadata: ImportMetadata): Long =
        if (metadata.timeSource == TimeSource.CAPTURE_MINUTE) MINUTE_MARGIN else SECOND_MARGIN

    /** The name without extension, case and the ` (2)` the server adds to a name that was taken. */
    fun stem(name: String): String {
        val base = ImportNames.base(name).lowercase(Locale.ROOT)
        return copyName.matchEntire(base)?.groupValues?.get(1) ?: base
    }

    private fun kind(file: ServerMediaFile) = if (file.video) MediaKind.VIDEO else MediaKind.IMAGE

    /** The capture time of a server file, else its modification time (epoch seconds). */
    private fun captured(file: ServerMediaFile): Long? = file.originalDateTime ?: file.lastModified

    /**
     * The server file [item] already is, with the rule that found it, among [candidates] (server files of its time).
     * [siblings] are the other items of the same search window: names say nothing when another of them fits too.
     */
    fun match(
        item: ImportItem,
        candidates: List<ServerMediaFile>,
        siblings: List<ImportItem> = emptyList(),
    ): Pair<ServerMediaFile, Rule>? {
        val time = item.takenAt
        if (time == null || !item.metadata.isCaptureTime) return null
        if (item.metadata.timeSource == TimeSource.CAPTURE) {
            backupRules(item, time, candidates, siblings)?.let { return it to Rule.BACKUP_RULES }
        }
        val sameKind = candidates.filter { kind(it) == item.kind }
        val itemStem = stem(item.name)
        if (item.size > 0) {
            sameKind.firstOrNull { it.size == item.size && stem(it.name) == itemStem }
                ?.let { return it to Rule.NAME_AND_SIZE }
        }
        if (item.metadata.timeSource == TimeSource.CAPTURE_MINUTE) return sameMinute(item, time, sameKind)
        if (item.source.keepsReducedCopies) return reducedCopy(item, time, sameKind)
        return null
    }

    private fun sameMinute(
        item: ImportItem,
        time: Long,
        sameKind: List<ServerMediaFile>,
    ): Pair<ServerMediaFile, Rule>? {
        val minute = Math.floorDiv(time, MINUTE)
        for (candidate in sameKind) {
            val seconds = captured(candidate) ?: continue
            val sameName = BackupMatcher.namesAgree(item.name, candidate.name)
            if (Math.floorDiv(seconds, MINUTE) == minute && (sameName || candidate.size == item.size)) {
                return candidate to Rule.SAME_MINUTE
            }
            // An EXIF time read without its offset: whole hours apart, the same minute of the hour.
            val difference = seconds - minute * MINUTE
            val hours = (difference.toDouble() / HOUR).roundToLong()
            if (sameName && hours != 0L && abs(hours) <= MAX_HOURS && abs(difference - hours * HOUR) < MINUTE) {
                return candidate to Rule.SAME_MINUTE
            }
        }
        return null
    }

    private fun reducedCopy(
        item: ImportItem,
        time: Long,
        sameKind: List<ServerMediaFile>,
    ): Pair<ServerMediaFile, Rule>? {
        val atSecond = sameKind.filter { file -> captured(file)?.let { abs(it - time) < TOLERANCE } == true }
        val candidate = atSecond.singleOrNull() ?: return null
        val width = item.metadata.originalWidth
        val height = item.metadata.originalHeight
        val w = candidate.width
        val h = candidate.height
        if (width != null && height != null && w != null && h != null && width > 0 && height > 0 && w > 0 && h > 0) {
            val ratio = max(width, height).toDouble() / min(width, height)
            val other = max(w, h).toDouble() / min(w, h)
            if (abs(ratio - other) / other >= RATIO_TOLERANCE) return null
        }
        return candidate to Rule.REDUCED_COPY
    }

    // The backup's rules (iOS `BackupMatcher.Index.match`) for an item of an export.

    private fun isEdited(name: String): Boolean {
        val base = ImportNames.base(name)
        return base.contains(EDITED_SUFFIX, ignoreCase = true) || editedName.containsMatchIn(base)
    }

    /** An edited copy: Google's suffixes (`-edited`, `-bearbeitet`…) or the backup's names. */
    private fun isEditedItem(item: ImportItem): Boolean =
        GoogleTakeoutSidecars.editedSuffixes.any { ImportNames.base(item.name).endsWith(it) } || isEdited(item.name)

    private fun backupStem(name: String): String {
        var base = ImportNames.base(name)
        val index = base.indexOf(EDITED_SUFFIX, ignoreCase = true)
        if (index >= 0) base = base.removeRange(index, index + EDITED_SUFFIX.length)
        return base.lowercase(Locale.ROOT)
    }

    private fun numbers(name: String): List<String> = digits.findAll(ImportNames.base(name)).map { it.value }.toList()

    private fun containsNumber(name: String, number: String): Boolean {
        val base = ImportNames.base(name)
        var start = base.indexOf(number)
        while (start >= 0) {
            val end = start + number.length
            val before = if (start == 0) null else base[start - 1]
            val after = if (end == base.length) null else base[end]
            if (before?.isDigit() != true && after?.isDigit() != true) return true
            start = base.indexOf(number, end)
        }
        return false
    }

    private fun namesAgree(localStem: String, localNumbers: List<String>, candidate: ServerMediaFile): Boolean {
        if (localStem == backupStem(candidate.name)) return true
        return localNumbers.isNotEmpty() && localNumbers.all { containsNumber(candidate.name, it) }
    }

    private fun sameSecond(file: ServerMediaFile, time: Long): Boolean =
        file.originalDateTime?.let { abs(it - time) < TOLERANCE } == true ||
            file.lastModified?.let { abs(it - time) < TOLERANCE } == true

    private fun isAmbiguous(item: ImportItem, time: Long, siblings: List<ImportItem>): Boolean {
        val stem = backupStem(item.name)
        val numbers = numbers(item.name)
        val raw = BackupMatcher.isRaw(item.name)
        val edited = isEditedItem(item)
        return siblings.any { other ->
            val otherTime = other.takenAt
            other.id != item.id && other.kind == item.kind && isEditedItem(other) == edited &&
                BackupMatcher.isRaw(other.name) == raw && otherTime != null && abs(otherTime - time) < TOLERANCE &&
                (backupStem(other.name) == stem || numbers(other.name) == numbers)
        }
    }

    private fun backupRules(
        item: ImportItem,
        time: Long,
        candidates: List<ServerMediaFile>,
        siblings: List<ImportItem>,
    ): ServerMediaFile? {
        val raw = BackupMatcher.isRaw(item.name)
        val edited = isEditedItem(item)
        val stem = backupStem(item.name)
        val numbers = numbers(item.name)
        val sameKind = candidates.filter { kind(it) == item.kind && BackupMatcher.isRaw(it.name) == raw }
        val byName = !isAmbiguous(item, time, siblings)
        if (item.size > 0) sameKind.firstOrNull { it.size == item.size && sameSecond(it, time) }?.let { return it }
        val atSameSecond = sameKind.filter { isEdited(it.name) == edited && sameSecond(it, time) }
        if (byName) atSameSecond.firstOrNull { namesAgree(stem, numbers, it) }?.let { return it }
        if (!byName) return null
        // Captured whole hours before or after, with names that agree: EXIF read without its offset.
        return sameKind.firstOrNull { candidate ->
            val capturedAt = candidate.originalDateTime ?: return@firstOrNull false
            val difference = (capturedAt - time).toDouble()
            val hours = (difference / HOUR).roundToLong()
            isEdited(candidate.name) == edited && namesAgree(stem, numbers, candidate) && hours != 0L &&
                abs(hours) <= MAX_HOURS && abs(difference - hours * HOUR) < TOLERANCE
        }
    }

    /**
     * Items in groups whose capture times lie within a day, so one server search covers a group (at most 200 items).
     * Items without a capture time (none, or only when it was posted) go in groups of their own.
     */
    fun windows(items: List<ImportItem>): List<List<ImportItem>> {
        val windows = mutableListOf<List<ImportItem>>()
        var current = mutableListOf<ImportItem>()
        var start: Long? = null
        for (item in items) {
            val date = if (item.metadata.isCaptureTime) item.takenAt else null
            val first = start
            if (first != null && date != null && date - first <= DAY && current.size < WINDOW_ITEMS) {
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

    /** The span of capture times a window's server search covers (epoch seconds), or null without capture times. */
    fun searchSpan(window: List<ImportItem>): LongRange? {
        val timed = window.filter { it.metadata.isCaptureTime }
        val first = timed.mapNotNull { it.takenAt }.minOrNull() ?: return null
        val last = timed.mapNotNull { it.takenAt }.max()
        val margin = timed.maxOf { margin(it.metadata) }
        return (first - margin)..(last + margin)
    }

    private const val DAY = 24 * HOUR
    private const val WINDOW_ITEMS = 200
}
