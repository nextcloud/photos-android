/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.data.connectivity.NetworkMonitor
import kotlinx.coroutines.flow.MutableStateFlow

/** A network that tests switch on and off. */
class FakeNetworkMonitor(online: Boolean = true, metered: Boolean = false) : NetworkMonitor {
    override val online = MutableStateFlow(online)
    override val metered = MutableStateFlow(metered)
}
