/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.accounts

import kotlinx.coroutines.flow.Flow

/** Remembers which account is current. Separate from the accounts DB so that it can be faked in tests. */
interface CurrentAccountStore {
    val currentId: Flow<String?>

    suspend fun setCurrentId(id: String?)
}
