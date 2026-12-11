/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

/**
 * Edit recipes of photos that are gone for good (SPEC §7.16, as iOS `OrphanRecipes`, iOS SPEC §22.5.3).
 *
 * A recipe stays when its photo is deleted, so that restoring it from the trash bin brings its edit back. After a
 * completed full reconciliation of the library the recipes are looked at (at most once a day, [INTERVAL_SECONDS]) and
 * one is removed only when all of this holds:
 * 1. its photo is not in the library's index nor in an album the app knows (photos of albums shared with the user are
 *    not in the user's files, so the search by file id would not find them),
 * 2. the server knows no file with its file id anywhere in the user's files (a search over the whole tree, so a photo
 *    moved out of the timeline folders, into a shared or a group folder keeps its recipe),
 * 3. the file id is not in the trash bin (also not inside a trashed folder),
 * 4. and this was already so at a look at least [GRACE_SECONDS] (30 days) earlier.
 *
 * Every look must prove that it can see: the search includes a file id the index has (the canary) and must find it;
 * any error, an unreadable trash bin or a missing canary skips the round and removes nothing.
 */
object OrphanRecipes {
    /** How long a recipe must have been seen orphaned (at two looks) before it is removed: 30 days. */
    const val GRACE_SECONDS = 30L * 86_400

    /** The shortest time between two looks: a day. */
    const val INTERVAL_SECONDS = 86_400L

    /**
     * What one look decided: recipes to [remove] now, and those seen orphaned with the time (epoch seconds) they
     * were first seen so, kept for the next look ([marks]).
     */
    data class Plan(val remove: Set<Long> = emptySet(), val marks: Map<Long, Long> = emptyMap())

    /**
     * The decision of one look. [candidates] are the recipes whose photo is not in the index; [existing] and
     * [trashed] what the server said about them; [marks] the previous look's; [now] in epoch seconds.
     */
    fun plan(
        candidates: Set<Long>,
        existing: Set<Long>,
        trashed: Set<Long>,
        marks: Map<Long, Long>,
        now: Long,
        grace: Long = GRACE_SECONDS,
    ): Plan {
        val remove = mutableSetOf<Long>()
        val kept = mutableMapOf<Long, Long>()
        candidates.filter { it !in existing && it !in trashed }.forEach { fileId ->
            val since = marks[fileId] ?: now
            if (now - since >= grace) remove += fileId else kept[fileId] = since
        }
        return Plan(remove, kept)
    }

    /** A look is due: none yet, the last one is a day old, or the clock went back. */
    fun isDue(lastLook: Long?, now: Long, interval: Long = INTERVAL_SECONDS): Boolean =
        lastLook == null || now - lastLook >= interval || now < lastLook
}
