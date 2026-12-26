/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds back the syncs of app start (the Library's launch sync and an overdue periodic sync of every account) until
 * the Library has shown the photos already in the index, or [MAX_WAIT_MILLIS] passed (SPEC §4.2: the UI never waits
 * for the network). A sync that reconciles writes the whole index again in pages; while it does, the Library's first
 * read of the index waited for those writes and showed nothing for seconds.
 *
 * Opened once per process: later syncs (account switch, back online, pull to refresh) never wait.
 */
@Singleton
class LaunchSyncGate @Inject constructor() {
    private val opened = CompletableDeferred<Unit>()

    val isOpen: Boolean get() = opened.isCompleted

    /** The Library shows the index of the current account: the syncs may start. */
    fun open() {
        opened.complete(Unit)
    }

    /** Waits until [open] was called, at most [MAX_WAIT_MILLIS] (nothing may show the Library, as in a worker). */
    suspend fun await() {
        if (isOpen) return
        if (withTimeoutOrNull(MAX_WAIT_MILLIS) { opened.await() } == null) open()
    }

    companion object {
        /** Long enough for the first frame of a large library on a slow phone, short enough for a background sync. */
        const val MAX_WAIT_MILLIS = 3_000L
    }
}
