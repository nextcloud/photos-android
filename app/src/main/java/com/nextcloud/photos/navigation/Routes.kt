/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.navigation

import androidx.navigation3.runtime.NavKey
import com.nextcloud.photos.core.model.TimelineFilter
import kotlinx.serialization.Serializable

/** Navigation 3 routes of the app (SPEC §4.6). Features don't know each other; they navigate through these. */
sealed interface Route : NavKey

@Serializable
data class LoginRoute(val loginLink: String? = null) : Route

@Serializable
data object HomeRoute : Route

/** A collection from the library, for example Favourites. */
@Serializable
data class CollectionRoute(val filter: TimelineFilter) : Route

@Serializable
data object SettingsRoute : Route

@Serializable
data object AccountsRoute : Route

@Serializable
data object TimelineFoldersRoute : Route

@Serializable
data object ServerInfoRoute : Route

@Serializable
data object AboutRoute : Route

@Serializable
data object LicensesRoute : Route

@Serializable
data class ViewerRoute(val fileId: Long) : Route
