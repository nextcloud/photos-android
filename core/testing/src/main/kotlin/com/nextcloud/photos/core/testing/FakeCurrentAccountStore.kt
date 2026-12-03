/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.data.accounts.CurrentAccountStore
import kotlinx.coroutines.flow.MutableStateFlow

class FakeCurrentAccountStore(initial: String? = null) : CurrentAccountStore {
    override val currentId = MutableStateFlow(initial)

    override suspend fun setCurrentId(id: String?) {
        currentId.value = id
    }
}
