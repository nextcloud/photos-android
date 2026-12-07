/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import com.nextcloud.photos.core.data.media.MediaProbes
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Collects the tiles shown in the grid whose header is worth reading (SPEC §6.4): videos without a duration and photos
 * named like motion photos. Each file is asked for once; requests are gathered for a moment, so that one write
 * updates the grid.
 */
class TileProbes(scope: CoroutineScope, private val probe: suspend (List<Long>) -> Unit) {
    private val requests = Channel<Long>(Channel.UNLIMITED)

    // Main thread only (tile binding).
    private val requested = mutableSetOf<Long>()

    init {
        scope.launch {
            for (first in requests) {
                delay(BATCH_MS)
                val batch = mutableListOf(first)
                while (true) batch += requests.tryReceive().getOrNull() ?: break
                probe(batch)
            }
        }
    }

    /** A tile is on screen. */
    fun shown(entry: TimelineEntry) {
        // A device photo (SPEC §7.18.7) has no server file to read.
        if (entry.isOnDevice) return
        val wanted = when (entry.kind) {
            MediaKind.VIDEO -> entry.durationMs == null

            MediaKind.IMAGE ->
                !entry.isMotionPhoto && MediaProbes.looksLikeMotionPhoto(entry.path.substringAfterLast('/'))
        }
        if (wanted && requested.add(entry.fileId)) requests.trySend(entry.fileId)
    }

    private companion object {
        const val BATCH_MS = 300L
    }
}
