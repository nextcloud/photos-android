/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.stacks

import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import java.text.Normalizer

/**
 * Stacks (TL-6, as iOS and photos-extended-api.md stack-same-shot-variants):
 * - same shot: same folder and the same normalised shot name (RAW+JPEG, original+edited, "~2" copies);
 * - bursts the camera marked in the file name ("_BURST" + number), the "COVER" frame leads.
 * Quick runs of single shots are not stacked (iOS round 4 decision). The leader keeps its place in the timeline.
 */
object Stacks {

    /** Shot name: base name without extension and edit suffixes, IMG_E1234 → IMG_1234, lower case, NFC. */
    fun shotName(name: String): String {
        var base = Normalizer.normalize(name.substringBeforeLast('.'), Normalizer.Form.NFC).lowercase()
        do {
            val before = base
            base = base.replace(EDITED_PARENTHESES, "").replace(EDITED_WORD, "").replace(TILDE_COPY, "").trim()
        } while (base != before)
        return APPLE_EDIT.replace(base) { "img_" + it.groupValues[1] }
    }

    /** Burst group key of camera-marked bursts ("IMG_20240101_120000_BURST001_COVER.jpg"), or null. */
    fun burstKey(name: String): String? {
        val lower = name.lowercase()
        val index = lower.indexOf(BURST)
        return if (index > 0) lower.substring(0, index) else null
    }

    /**
     * Groups [entries] (newest first) into stacks; each result entry is a leader with [TimelineEntry.stackMembers].
     * Single entries come back unchanged. The order of leaders follows the input.
     */
    fun build(entries: List<TimelineEntry>): List<TimelineEntry> {
        val groups = LinkedHashMap<String, MutableList<TimelineEntry>>()
        entries.forEach { entry ->
            val name = entry.path.substringAfterLast('/')
            val folder = entry.path.substringBeforeLast('/', "")
            val key = burstKey(name)?.let { "$folder/burst:$it" } ?: "$folder/${shotName(name)}"
            groups.getOrPut(key) { mutableListOf() } += entry
        }
        val leaders = HashMap<Long, TimelineEntry>()
        groups.values.forEach { group ->
            if (group.size == 1) return@forEach
            val leader = group.minWith(compareBy<TimelineEntry> { rank(it) }.thenBy { entries.indexOf(it) })
            leaders[leader.fileId] = leader.copy(stackMembers = (group - leader).map { it.fileId })
            group.filter { it !== leader }.forEach { leaders[it.fileId] = HIDDEN }
        }
        return entries.mapNotNull { entry ->
            when (val leader = leaders[entry.fileId]) {
                null -> entry
                HIDDEN -> null
                else -> leader
            }
        }
    }

    /** Lower is better: the burst cover, then video +4, edited +2, JPEG +1 count against an entry. */
    private fun rank(entry: TimelineEntry): Int {
        val name = entry.path.substringAfterLast('/').lowercase()
        if (BURST in name && COVER in name) return Int.MIN_VALUE
        var rank = 0
        if (entry.kind == MediaKind.VIDEO) rank += VIDEO_PENALTY
        if (isEdited(name)) rank += EDITED_PENALTY
        if (entry.mimeType == "image/jpeg") rank += JPEG_PENALTY
        return rank
    }

    private fun isEdited(name: String): Boolean {
        val base = name.substringBeforeLast('.')
        return EDITED_PARENTHESES.containsMatchIn(base) || EDITED_WORD.containsMatchIn(base) ||
            APPLE_EDIT.containsMatchIn(base)
    }

    private val EDITED_PARENTHESES = Regex("""\s*\(edited\)$""")
    private val EDITED_WORD = Regex("""[-_ ](edited|bearbeitet|modifié|editado|modificato|bewerkt)$""")
    private val TILDE_COPY = Regex("""~\d+$""")
    private val APPLE_EDIT = Regex("""^img_e(\d+)""")
    private const val BURST = "_burst"
    private const val COVER = "cover"
    private const val VIDEO_PENALTY = 4
    private const val EDITED_PENALTY = 2
    private const val JPEG_PENALTY = 1

    /** Marker for members hidden under their leader. */
    private val HIDDEN = TimelineEntry(-1, 0, MediaKind.IMAGE, "", "", null, null, false, false, null)
}
