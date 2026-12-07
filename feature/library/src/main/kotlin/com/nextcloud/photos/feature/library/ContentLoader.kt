/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Reads an album's content (AL-2) or a folder's (FS-1, FS-2) from the server for its grid with [load], and tells how
 * that went as the library's [SyncStatus]: running, last success, failure.
 */
internal class ContentLoader<K>(
    private val scope: CoroutineScope,
    private val account: Flow<Account?>,
    private val load: suspend (Account, K) -> Unit,
) {
    val status = MutableStateFlow(SyncStatus())

    fun refresh(key: K) {
        scope.launch {
            val current = account.first() ?: return@launch
            status.value = status.value.copy(running = true)
            val failure = try {
                load(current, key)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                (e as? NetworkException)?.failure ?: NetworkFailure.OTHER
            }
            status.value = SyncStatus(
                lastSuccess = if (failure == null) System.currentTimeMillis() / MILLIS else status.value.lastSuccess,
                failure = failure,
            )
        }
    }

    private companion object {
        const val MILLIS = 1000L
    }
}
