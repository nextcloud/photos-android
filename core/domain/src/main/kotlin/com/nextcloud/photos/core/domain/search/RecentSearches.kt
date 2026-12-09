/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import com.nextcloud.photos.core.model.SearchFilter

/**
 * The last searches of an account, newest first (SPEC §7.7, as iOS `RecentSearches`): each one its chips, at most
 * [LIMIT]. The same chips in another order are the same search.
 */
data class RecentSearches(val entries: List<List<SearchFilter>> = emptyList()) {
    val isEmpty: Boolean get() = entries.isEmpty()

    /** Puts a search on top. */
    fun add(filters: List<SearchFilter>): RecentSearches {
        if (filters.isEmpty()) return this
        val key = key(filters)
        return RecentSearches((listOf(filters) + entries.filterNot { key(it) == key }).take(LIMIT))
    }

    fun remove(filters: List<SearchFilter>): RecentSearches {
        val key = key(filters)
        return RecentSearches(entries.filterNot { key(it) == key })
    }

    companion object {
        const val LIMIT = 8

        fun key(filters: List<SearchFilter>): String = filters.map { it.key }.sorted().joinToString("\n")
    }
}
