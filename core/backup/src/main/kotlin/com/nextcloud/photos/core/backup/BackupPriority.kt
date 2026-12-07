/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import com.nextcloud.photos.core.model.AccountId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The files the user asked to back up now (SPEC §7.18.7, as iOS `BackupEngine.prioritize`): the next run uploads them
 * before the rest of the queue. The request is forgotten once a run went through; it lives in this process only, as
 * the runs do.
 */
@Singleton
class BackupPriority @Inject constructor() {
    private val wanted = HashMap<AccountId, Set<Long>>()

    @Synchronized
    fun add(account: AccountId, mediaStoreIds: Collection<Long>) {
        wanted[account] = wanted[account].orEmpty() + mediaStoreIds
    }

    /** The MediaStore ids to upload first. */
    @Synchronized
    fun of(account: AccountId): Set<Long> = wanted[account].orEmpty()

    /** A run went through: what it was asked for is done (or failed with its reason). */
    @Synchronized
    fun done(account: AccountId, mediaStoreIds: Set<Long>) {
        val left = wanted[account].orEmpty() - mediaStoreIds
        if (left.isEmpty()) wanted -= account else wanted[account] = left
    }
}
