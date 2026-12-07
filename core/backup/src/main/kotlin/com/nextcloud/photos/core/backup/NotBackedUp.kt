/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupLedgerItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** The device's photos that are not backed up yet (SPEC §7.18.7), as the ledger knows them. */
interface NotBackedUpSource {
    /**
     * For the Library: only while the backup of [account] is on (the engine runs, the user wants it, MDM allows it),
     * the app may read the photos and "Show in Library" is on; otherwise empty.
     */
    fun library(account: AccountId): Flow<List<BackupLedgerItem>>

    /** For the backup screen's "Not backed up yet" (SPEC §7.18.6): the same while backup is on, whatever the option. */
    fun all(account: AccountId): Flow<List<BackupLedgerItem>>
}

@Singleton
class LedgerNotBackedUp @Inject constructor(
    private val availability: BackupAvailability,
    private val store: BackupSettingsStore,
    private val managed: ManagedConfigurationRepository,
    private val permissions: MediaPermissionSource,
    private val ledger: BackupLedgerReader,
) : NotBackedUpSource {
    override fun library(account: AccountId): Flow<List<BackupLedgerItem>> = items(account, library = true)

    override fun all(account: AccountId): Flow<List<BackupLedgerItem>> = items(account, library = false)

    private fun items(account: AccountId, library: Boolean): Flow<List<BackupLedgerItem>> = combine(
        availability.enabled,
        store.settings(account),
        managed.configuration.map { it.disableBackup },
    ) { enabled, settings, managedOff ->
        enabled && settings.wanted && !managedOff && (!library || settings.showInLibrary) &&
            permissions.state().canBackUp
    }
        .distinctUntilChanged()
        .flatMapLatest { on -> if (on) ledger.notBackedUp(account) else flowOf(emptyList()) }
        .distinctUntilChanged()
}
