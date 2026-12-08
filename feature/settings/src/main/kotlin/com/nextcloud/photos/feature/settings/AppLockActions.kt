/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import com.nextcloud.photos.core.model.AppLockTimeout

/**
 * App lock in Settings (SPEC §7.25): [onEnable] asks the user to authenticate first; without a screen lock on the
 * device ([deviceSecure] false) the switch explains that one is needed instead.
 */
data class AppLockActions(
    val deviceSecure: Boolean = true,
    val onEnable: () -> Unit = {},
    val onDisable: () -> Unit = {},
    val onTimeout: (AppLockTimeout) -> Unit = {},
    val onHideInRecents: (Boolean) -> Unit = {},
    val onOpenSecuritySettings: () -> Unit = {},
)
