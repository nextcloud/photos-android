/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Navigation 3 routes of the app (SPEC §4.6). Features don't know each other; they navigate through these. */
sealed interface Route : NavKey

@Serializable
data class LoginRoute(val loginLink: String? = null) : Route

@Serializable
data object HomeRoute : Route
