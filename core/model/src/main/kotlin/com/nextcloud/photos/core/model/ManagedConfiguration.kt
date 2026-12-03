/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * Settings an organisation sets through MDM (SPEC §5.1, Android counterpart of iOS §5.1.9). Unset values keep the
 * app's defaults.
 *
 * @param serverUrl the only server accounts may use; the login screen skips the address field
 * @param disableBackup no automatic backup (M3)
 * @param disableExternalSharing no public links or sharing to other apps (M2)
 * @param disableScreenshots FLAG_SECURE on every screen
 */
data class ManagedConfiguration(
    val serverUrl: String? = null,
    val disableBackup: Boolean = false,
    val disableExternalSharing: Boolean = false,
    val disableScreenshots: Boolean = false,
) {
    /** Whether an account on [url] is allowed; always true without a managed server. */
    fun allowsServer(url: String): Boolean = serverUrl == null || normalize(url) == normalize(serverUrl)

    private fun normalize(url: String) = url.trim().trimEnd('/').lowercase()
}
