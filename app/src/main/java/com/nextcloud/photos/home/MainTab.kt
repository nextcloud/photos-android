/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Search
import androidx.compose.ui.graphics.vector.ImageVector
import com.nextcloud.photos.R

/** The three destinations of SPEC §6.1. */
enum class MainTab(val label: Int, val icon: ImageVector, val selectedIcon: ImageVector) {
    LIBRARY(R.string.tab_library, Icons.Outlined.PhotoLibrary, Icons.Filled.PhotoLibrary),
    COLLECTIONS(R.string.tab_collections, Icons.Outlined.Collections, Icons.Filled.Collections),
    SEARCH(R.string.tab_search, Icons.Outlined.Search, Icons.Filled.Search),
}
