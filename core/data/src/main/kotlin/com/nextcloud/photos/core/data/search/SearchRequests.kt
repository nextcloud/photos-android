/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.search

import com.nextcloud.photos.core.model.SearchFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Searches asked for from outside the Search tab (the command palette's years and typed searches; the words of a
 * `search?q=` link, SPEC §4.6 and §7.23): the Search tab takes the newest one when it shows and [consume]s it.
 */
@Singleton
class SearchRequests @Inject constructor() {
    private val pending = MutableStateFlow<List<SearchFilter>?>(null)

    val requests: StateFlow<List<SearchFilter>?> = pending.asStateFlow()

    fun request(filters: List<SearchFilter>) {
        pending.value = filters
    }

    fun consume(filters: List<SearchFilter>) {
        pending.compareAndSet(filters, null)
    }

    private val pendingText = MutableStateFlow<String?>(null)

    /** Words to search for, read by the Search tab as if they were typed and committed. */
    val texts: StateFlow<String?> = pendingText.asStateFlow()

    fun requestText(text: String) {
        pendingText.value = text
    }

    fun consumeText(text: String) {
        pendingText.compareAndSet(text, null)
    }
}
