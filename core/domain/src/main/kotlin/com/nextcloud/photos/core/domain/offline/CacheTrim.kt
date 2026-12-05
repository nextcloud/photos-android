/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.offline

/** A file of a cache: its name, size and when it was last used (epoch millis). */
data class CachedFile(val name: String, val bytes: Long, val lastUsed: Long)

/**
 * Least recently used first (SPEC §5.4, as iOS §5.5.2: the originals cache has its own cap): the files to delete so
 * that the rest fits within [limit] bytes. Files in [keep] (in use right now) stay even when the cache is then still
 * over its limit.
 */
object CacheTrim {
    fun evictions(files: List<CachedFile>, limit: Long, keep: Set<String> = emptySet()): List<String> {
        var total = files.sumOf { it.bytes }
        val evicted = mutableListOf<String>()
        val candidates = files.filterNot {
            it.name in keep
        }.sortedWith(compareBy<CachedFile> { it.lastUsed }.thenBy { it.name })
        for (file in candidates) {
            if (total <= limit) break
            evicted += file.name
            total -= file.bytes
        }
        return evicted
    }
}
