/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.accounts

import com.nextcloud.photos.core.model.AccountId

/**
 * Deletes what one part of the app stores for an account. Every module that keeps per-account data (library
 * database, caches, offline files, push registration, widgets, scheduled work) contributes one with
 * `@IntoSet`, and [AccountRepository.remove] runs all of them (as iOS AccountPurge, SPEC §4.3).
 */
fun interface AccountCleanup {
    suspend fun cleanUp(accountId: AccountId)
}
