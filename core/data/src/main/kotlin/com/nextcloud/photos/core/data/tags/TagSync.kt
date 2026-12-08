/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.tags

import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Copies who has which tag into the library database after a sync ([TagRepository.refreshMembers], as iOS
 * `LabelSync`), at most every 30 minutes, in the background: search finds photos by tag (SR-3), also offline.
 */
@Singleton
class TagSync(
    private val tags: TagRepository,
    private val features: ServerFeaturesRepository,
    private val clock: Clock,
    private val scope: CoroutineScope,
) {
    @Inject
    constructor(tags: TagRepository, features: ServerFeaturesRepository, clock: Clock) :
        this(tags, features, clock, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    private val running = ConcurrentHashMap<AccountId, Mutex>()
    private val lastRun = ConcurrentHashMap<AccountId, Long>()

    /** Runs [refreshIfDue] in the background: a sync does not wait for it. */
    fun start(account: Account) {
        scope.launch { refreshIfDue(account) }
    }

    /**
     * Reads the tags when the server has them and the last run is 30 minutes ago; a second call while one runs returns
     * at once. Failures (offline, server errors) end the run quietly: the next sync tries again.
     */
    suspend fun refreshIfDue(account: Account) {
        if (features.observeCurrent(account)?.systemTags != true) return
        val now = clock.millis()
        if (now - (lastRun[account.id] ?: 0) < INTERVAL_MS) return
        val lock = running.getOrPut(account.id) { Mutex() }
        if (!lock.tryLock()) return
        try {
            val read = tags.refreshMembers(account)
            lastRun[account.id] = now
            PhotosLog.d(TAG, "Tags refreshed, $read read again")
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            PhotosLog.d(TAG, "Tags not refreshed", e)
        } finally {
            lock.unlock()
        }
    }

    private companion object {
        const val TAG = "TagSync"
        const val INTERVAL_MS = 30 * 60 * 1000L
    }
}
