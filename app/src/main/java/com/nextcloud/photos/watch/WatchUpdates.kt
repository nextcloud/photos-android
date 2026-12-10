/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.watch

import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.WatchDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Where digests go: the Wear OS app over the Wearable Data Layer (gplay and qa), nowhere in the other flavors. */
interface WatchSender {
    /** A watch with the app is paired (connected or not); without one nothing is made. */
    suspend fun hasWatch(): Boolean

    suspend fun send(watchPackage: WatchPackage)
}

/**
 * Keeps the watch's digest current (SPEC §10, as iOS `WatchBridge`) while the app runs: after a sync (memories and
 * favourites change), when the day changes, and when app lock or the account change. Only a changed digest is sent;
 * the Data Layer sends a JPEG the watch already has only once.
 */
@Singleton
class WatchUpdates @Inject constructor(
    private val accounts: AccountRepository,
    private val settings: SettingsRepository,
    private val library: WatchLibrary,
    private val builder: WatchDigestBuilder,
    private val sender: WatchSender,
) {
    private var lastSent: String? = null

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    fun start(scope: CoroutineScope) {
        scope.launch {
            combine(
                settings.settings.map { it.appLock }.distinctUntilChanged(),
                accounts.currentAccount.distinctUntilChanged(),
            ) { lock, account -> lock to account }
                .flatMapLatest { (lock, account) ->
                    if (lock || account == null) flowOf(Unit) else library.changes(account)
                }
                .debounce(DEBOUNCE_MILLIS)
                .collect { runCatching { update() }.onFailure { PhotosLog.w(TAG, "Watch digest not sent", it) } }
        }
    }

    /** Sends the digest when a watch is there and it changed. */
    suspend fun update() {
        if (!sender.hasWatch()) return
        val watchPackage = builder.build()
        val key = key(watchPackage)
        if (key == lastSent) return
        sender.send(watchPackage)
        lastSent = key
        PhotosLog.i(TAG, "Watch digest sent: ${watchPackage.digest.photos.size} photos")
    }

    private fun key(watchPackage: WatchPackage): String = watchPackage.digest.encode()

    private companion object {
        const val TAG = "Watch"
        const val DEBOUNCE_MILLIS = 3_000L
    }
}

/** No watch app in this flavor (SPEC §10: the Data Layer needs Play Services). */
class NoWatchSender @Inject constructor() : WatchSender {
    override suspend fun hasWatch(): Boolean = false

    override suspend fun send(watchPackage: WatchPackage) = Unit
}

/** The digest's photo files must match its names; anything else is never sent. */
internal fun WatchPackage.isConsistent(): Boolean =
    files.keys == digest.files && files.keys.all(WatchDigest::isValidFileName)
