/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.cleanup

import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.model.AccountId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Find similar photos" (SPEC §7.15, as iOS Settings › Search): on by default; while it is on, the photos are compared
 * on this device for Clean up's similar shots ([SimilarScheduler]); turning it off stops the comparison and deletes
 * what was compared, in every account (off means gone, as iOS deletes the stored prints).
 */
@Singleton
class SimilarComparison @Inject constructor(
    private val settings: SettingsRepository,
    private val accounts: AccountRepository,
    private val databases: LibraryDatabases,
    private val scheduler: SimilarScheduler,
) {
    val enabled: Flow<Boolean> = settings.settings.map { it.findSimilar }.distinctUntilChanged()

    /** How far this device compared the photos of [account] (Settings: "Photos compared"). */
    fun progress(account: AccountId): Flow<SimilarCounts> = databases.get(account).similarityDao().observeCounts()
        .map { SimilarCounts(total = it.total, compared = it.compared) }
        .distinctUntilChanged()

    suspend fun isEnabled(): Boolean = enabled.first()

    /** The switch; off cancels the comparisons and deletes their results. On asks for one in the background. */
    suspend fun setEnabled(enabled: Boolean) {
        settings.setFindSimilar(enabled)
        for (account in accounts.accounts.first()) {
            if (enabled) {
                scheduler.schedule(account.id)
            } else {
                scheduler.cancel(account.id)
                databases.get(account.id).similarityDao().deleteAll()
            }
        }
    }
}
