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

@Serializable
data object SettingsRoute : Route

@Serializable
data object AccountsRoute : Route

@Serializable
data object TimelineFoldersRoute : Route

@Serializable
data object ServerInfoRoute : Route

/** Settings › Storage (SPEC §7.19). */
@Serializable
data object StorageRoute : Route

@Serializable
data object AboutRoute : Route

@Serializable
data object LicensesRoute : Route

/** The transfers view (SPEC §7.17). */
@Serializable
data object UploadsRoute : Route

@Serializable
data class ViewerRoute(val fileId: Long, val albumId: Long? = null) : Route
