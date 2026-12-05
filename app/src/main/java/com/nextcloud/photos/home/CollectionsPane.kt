/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.nextcloud.photos.R
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.navigation.openDetail
import kotlinx.serialization.Serializable

/** The Collections tab's own back stack: the list, and the collection open in it. */
@Serializable
data object CollectionsListKey : NavKey

@Serializable
data class CollectionKey(val filter: TimelineFilter) : NavKey

@Serializable
data class AlbumKey(val id: Long) : NavKey

/** What the Collections list opens next to it or instead of it. */
sealed interface OpenCollection {
    /** Favourites, Photos or Videos. */
    data class Filter(val filter: TimelineFilter) : OpenCollection

    /** An album (AL-2), by its local id. */
    data class Album(val id: Long) : OpenCollection
}

private fun OpenCollection.key(): NavKey = when (this) {
    is OpenCollection.Filter -> CollectionKey(filter)
    is OpenCollection.Album -> AlbumKey(id)
}

private fun NavKey.opened(): OpenCollection? = when (this) {
    is CollectionKey -> OpenCollection.Filter(filter)
    is AlbumKey -> OpenCollection.Album(id)
    else -> null
}

/**
 * The Collections tab as list-detail (SPEC §6.1): on expanded windows the list stays on the left and the open
 * collection's grid fills the rest; on compact and medium windows the collection replaces the list, under the same
 * navigation bar or rail. Navigation 3 with Material 3's list-detail scene.
 *
 * @param list the collections and albums, with the one open next to them selected
 * @param detail a collection's or album's photos; its back arrow closes it
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun CollectionsPane(
    list: @Composable (selected: OpenCollection?, onOpen: (OpenCollection) -> Unit) -> Unit,
    detail: @Composable (open: OpenCollection, onBack: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    initial: OpenCollection? = null,
) {
    val backStack = if (initial == null) {
        rememberNavBackStack(CollectionsListKey)
    } else {
        rememberNavBackStack(CollectionsListKey, initial.key())
    }
    val strategy = rememberListDetailSceneStrategy<NavKey>(
        // Back closes the detail next to the list, as on a phone.
        backNavigationBehavior = BackNavigationBehavior.PopLatest,
    )
    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        onBack = { backStack.removeLastOrNull() },
        sceneStrategies = listOf(strategy),
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<CollectionsListKey>(
                metadata = ListDetailSceneStrategy.listPane(detailPlaceholder = { CollectionsPlaceholder() }),
            ) {
                val selected = backStack.lastOrNull()?.opened()
                list(selected) { open -> backStack.openDetail(open.key()) { it is CollectionsListKey } }
            }
            entry<CollectionKey>(metadata = ListDetailSceneStrategy.detailPane()) { key ->
                detail(OpenCollection.Filter(key.filter)) { backStack.removeLastOrNull() }
            }
            entry<AlbumKey>(metadata = ListDetailSceneStrategy.detailPane()) { key ->
                detail(OpenCollection.Album(key.id)) { backStack.removeLastOrNull() }
            }
        },
    )
}

/** Next to the list until a collection is chosen. */
@Composable
private fun CollectionsPlaceholder() {
    StateMessage(icon = Icons.Outlined.Collections, title = stringResource(R.string.collections_choose))
}
