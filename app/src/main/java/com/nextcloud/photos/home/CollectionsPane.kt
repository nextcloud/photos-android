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
import androidx.compose.runtime.LaunchedEffect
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
import com.nextcloud.photos.core.model.FolderPaths
import com.nextcloud.photos.core.model.FolderView
import com.nextcloud.photos.core.model.MapSelection
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.feature.discover.cleanup.CleanUpSection
import com.nextcloud.photos.navigation.openDetail
import kotlinx.serialization.Serializable

/** The Collections tab's own back stack: the list, and the collection open in it. */
@Serializable
data object CollectionsListKey : NavKey

@Serializable
data class CollectionKey(val filter: TimelineFilter) : NavKey

@Serializable
data class AlbumKey(val id: Long) : NavKey

/** A folder; [highlight] is the photo "Show in folder" (FS-3) opened it for. */
@Serializable
data class FolderKey(val view: FolderView, val path: String, val highlight: Long? = null) : NavKey

@Serializable
data object ArchiveKey : NavKey

@Serializable
data object RecentlyDeletedKey : NavKey

@Serializable
data object MemoriesKey : NavKey

@Serializable
data object CleanUpKey : NavKey

@Serializable
data class CleanUpSectionKey(val section: CleanUpSection) : NavKey

@Serializable
data class MemoryKey(val id: String) : NavKey

@Serializable
data object TagsKey : NavKey

@Serializable
data object PeopleKey : NavKey

@Serializable
data class PersonKey(val id: Long) : NavKey

@Serializable
data class TagKey(val id: Long) : NavKey

@Serializable
data object PlacesKey : NavKey

@Serializable
data object SmartAlbumsKey : NavKey

@Serializable
data class SmartAlbumKey(val id: String) : NavKey

@Serializable
data object InsightsKey : NavKey

@Serializable
data object StickersKey : NavKey

/** The family library's suggestions (SPEC §8). */
@Serializable
data object FamilyReviewKey : NavKey

/** The family library's options (SPEC §8). */
@Serializable
data object FamilyOptionsKey : NavKey

/** A bar of Insights' photos (`InsightsFilter.encode`) and its title. */
@Serializable
data class InsightsPhotosKey(val filter: String, val title: String) : NavKey

/** A place's or a map area's photos (`MapSelection.encode`). */
@Serializable
data class MapPhotosKey(val selection: String) : NavKey

/** The travel map, or its countries. */
@Serializable
data class TravelKey(val countries: Boolean = false) : NavKey

/** "Then and now": all spots, or one spot by its id. */
@Serializable
data class ThenAndNowKey(val spot: String? = null) : NavKey

/** What the Collections list opens next to it or instead of it. */
sealed interface OpenCollection {
    /** Favourites, Photos or Videos. */
    data class Filter(val filter: TimelineFilter) : OpenCollection

    /** An album (AL-2), by its local id. */
    data class Album(val id: Long) : OpenCollection

    /**
     * A folder of the Folders or "Shared with you" view (FS-1, FS-2); "/" for the view itself. [highlight] is the photo
     * "Show in folder" (FS-3) opened it for: it is scrolled to and marked.
     */
    data class Folder(val view: FolderView, val path: String = FolderPaths.ROOT, val highlight: Long? = null) :
        OpenCollection

    /** The archive (SPEC §7.13). */
    data object Archive : OpenCollection

    /** The trash bin's photos and videos (SPEC §7.14). */
    data object RecentlyDeleted : OpenCollection

    /** Clean up (SPEC §7.15): duplicates, large videos, screenshots and screen recordings. */
    data object CleanUp : OpenCollection

    /** A section of Clean up that reviews and deletes, opened from it. */
    data class CleanUpPart(val section: CleanUpSection) : OpenCollection

    /** All memories (SPEC §7.12). */
    data object Memories : OpenCollection

    /** One memory (ME-4), opened from the memories. */
    data class Memory(val id: String) : OpenCollection

    /** The tags on the user's photos (TG-1). */
    data object Tags : OpenCollection

    /** A tag's photos (TG-3), by the server's tag id. */
    data class Tag(val id: Long) : OpenCollection

    /** Places: the map and the places (SPEC §7.8). */
    data object Places : OpenCollection

    /** A place's photos or those of an area of the map (MP-1, MP-2), opened from Places. */
    data class MapPhotos(val selection: MapSelection) : OpenCollection

    /** "Then and now" (SPEC §7.8, as iOS §15.6): all spots, or one spot by its id, opened from Places. */
    data class ThenAndNow(val spot: String? = null) : OpenCollection

    /** The travel map (SPEC §7.8, as iOS §15.6 TG-2), or its countries (TG-3), opened from Places. */
    data class Travel(val countries: Boolean = false) : OpenCollection

    /** The people Recognize found (PE-2). */
    data object People : OpenCollection

    /** A person's photos (PE-3), by Recognize's cluster id. */
    data class Person(val id: Long) : OpenCollection

    /** The saved searches (SR-5). */
    data object SmartAlbums : OpenCollection

    /** A smart album's photos (SR-5), by its id. */
    data class SmartAlbum(val id: String) : OpenCollection

    /** Insights (SPEC §7.8): cameras, lenses and settings. */
    data object Insights : OpenCollection

    /** The sticker book (SPEC §8). */
    data object Stickers : OpenCollection

    /** The family library's suggestions, from its card in Memories (SPEC §8). */
    data object FamilyReview : OpenCollection

    /** The family library's options, from its suggestions (SPEC §8). */
    data object FamilyOptions : OpenCollection

    /** The photos of a bar of Insights, as `InsightsFilter.encode` gives it, with the bar's title. */
    data class InsightsPhotos(val filter: String, val title: String) : OpenCollection
}

@Suppress("CyclomaticComplexMethod") // one branch per kind of collection
private fun OpenCollection.key(): NavKey = when (this) {
    is OpenCollection.Filter -> CollectionKey(filter)
    is OpenCollection.Album -> AlbumKey(id)
    is OpenCollection.Folder -> FolderKey(view, FolderPaths.normalize(path), highlight)
    OpenCollection.Archive -> ArchiveKey
    OpenCollection.RecentlyDeleted -> RecentlyDeletedKey
    OpenCollection.CleanUp -> CleanUpKey
    is OpenCollection.CleanUpPart -> CleanUpSectionKey(section)
    OpenCollection.Memories -> MemoriesKey
    is OpenCollection.Memory -> MemoryKey(id)
    OpenCollection.Tags -> TagsKey
    is OpenCollection.Tag -> TagKey(id)
    OpenCollection.Places -> PlacesKey
    is OpenCollection.MapPhotos -> MapPhotosKey(selection.encode())
    is OpenCollection.ThenAndNow -> ThenAndNowKey(spot)
    is OpenCollection.Travel -> TravelKey(countries)
    OpenCollection.People -> PeopleKey
    is OpenCollection.Person -> PersonKey(id)
    OpenCollection.SmartAlbums -> SmartAlbumsKey
    is OpenCollection.SmartAlbum -> SmartAlbumKey(id)
    OpenCollection.Insights -> InsightsKey
    OpenCollection.Stickers -> StickersKey
    OpenCollection.FamilyReview -> FamilyReviewKey
    OpenCollection.FamilyOptions -> FamilyOptionsKey
    is OpenCollection.InsightsPhotos -> InsightsPhotosKey(filter, title)
}

@Suppress("CyclomaticComplexMethod") // one branch per kind of collection
private fun NavKey.opened(): OpenCollection? = when (this) {
    is CollectionKey -> OpenCollection.Filter(filter)
    is AlbumKey -> OpenCollection.Album(id)
    is FolderKey -> OpenCollection.Folder(view, path, highlight)
    ArchiveKey -> OpenCollection.Archive
    RecentlyDeletedKey -> OpenCollection.RecentlyDeleted
    CleanUpKey -> OpenCollection.CleanUp
    is CleanUpSectionKey -> OpenCollection.CleanUpPart(section)
    MemoriesKey -> OpenCollection.Memories
    is MemoryKey -> OpenCollection.Memory(id)
    TagsKey -> OpenCollection.Tags
    is TagKey -> OpenCollection.Tag(id)
    PlacesKey -> OpenCollection.Places
    is MapPhotosKey -> MapSelection.decode(selection)?.let(OpenCollection::MapPhotos)
    is ThenAndNowKey -> OpenCollection.ThenAndNow(spot)
    is TravelKey -> OpenCollection.Travel(countries)
    PeopleKey -> OpenCollection.People
    is PersonKey -> OpenCollection.Person(id)
    SmartAlbumsKey -> OpenCollection.SmartAlbums
    is SmartAlbumKey -> OpenCollection.SmartAlbum(id)
    InsightsKey -> OpenCollection.Insights
    StickersKey -> OpenCollection.Stickers
    FamilyReviewKey -> OpenCollection.FamilyReview
    FamilyOptionsKey -> OpenCollection.FamilyOptions
    is InsightsPhotosKey -> OpenCollection.InsightsPhotos(filter, title)
    else -> null
}

/**
 * What a request opens next to the list: one detail, or for a folder (FS-3, "Show in folder") the folders from the
 * view's root down to it, as the breadcrumb shows them, so that Back goes up as if the user had walked there.
 */
internal fun OpenCollection.requestKeys(): List<NavKey> {
    if (this !is OpenCollection.Folder) return listOf(key())
    val trail = FolderPaths.trail(path)
    return trail.dropLast(1).map { FolderKey(view, it) } + key()
}

/**
 * Opens [key] from a detail (FS-1: a subfolder, or a folder of the breadcrumb): back to it when it is open already,
 * else on top, so that Back goes up again.
 */
private fun MutableList<NavKey>.openWithin(key: NavKey) {
    val index = indexOf(key)
    if (index >= 0) {
        while (lastIndex > index) removeAt(lastIndex)
    } else {
        add(key)
    }
}

/**
 * The Collections tab as list-detail (SPEC §6.1): on expanded windows the list stays on the left and the open
 * collection's grid fills the rest; on compact and medium windows the collection replaces the list, under the same
 * navigation bar or rail. Navigation 3 with Material 3's list-detail scene.
 *
 * @param list the collections and albums, with the one open next to them selected
 * @param detail a collection's, album's or folder's photos; its back arrow closes it, and it can open another one
 *   on top (a subfolder, FS-1)
 * @param request a collection a link or "Show in folder" (FS-3) opens (SPEC §4.6); [onRequestHandled] is called once
 *   it is open
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun CollectionsPane(
    list: @Composable (selected: OpenCollection?, onOpen: (OpenCollection) -> Unit) -> Unit,
    detail: @Composable (open: OpenCollection, onBack: () -> Unit, onOpen: (OpenCollection) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    initial: OpenCollection? = null,
    request: OpenCollection? = null,
    onRequestHandled: () -> Unit = {},
) {
    val backStack = if (initial == null) {
        rememberNavBackStack(CollectionsListKey)
    } else {
        rememberNavBackStack(CollectionsListKey, initial.key())
    }
    // A link opens a collection (SPEC §4.6): next to the list, instead of what was open.
    LaunchedEffect(request) {
        if (request != null) {
            val keys = request.requestKeys()
            backStack.openDetail(keys.first()) { it is CollectionsListKey }
            backStack.addAll(keys.drop(1))
            onRequestHandled()
        }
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
            val back = { backStack.removeLastOrNull() }
            val within = { open: OpenCollection -> backStack.openWithin(open.key()) }
            entry<CollectionKey>(metadata = ListDetailSceneStrategy.detailPane()) { key ->
                detail(OpenCollection.Filter(key.filter), { back() }, within)
            }
            entry<AlbumKey>(metadata = ListDetailSceneStrategy.detailPane()) { key ->
                detail(OpenCollection.Album(key.id), { back() }, within)
            }
            entry<FolderKey>(metadata = ListDetailSceneStrategy.detailPane()) { key ->
                detail(OpenCollection.Folder(key.view, key.path, key.highlight), { back() }, within)
            }
            entry<ArchiveKey>(metadata = ListDetailSceneStrategy.detailPane()) {
                detail(OpenCollection.Archive, { back() }, within)
            }
            entry<RecentlyDeletedKey>(metadata = ListDetailSceneStrategy.detailPane()) {
                detail(OpenCollection.RecentlyDeleted, { back() }, within)
            }
            entry<CleanUpKey>(metadata = ListDetailSceneStrategy.detailPane()) {
                detail(OpenCollection.CleanUp, { back() }, within)
            }
            entry<CleanUpSectionKey>(metadata = ListDetailSceneStrategy.detailPane()) { key ->
                detail(OpenCollection.CleanUpPart(key.section), { back() }, within)
            }
            entry<MemoriesKey>(metadata = ListDetailSceneStrategy.detailPane()) {
                detail(OpenCollection.Memories, { back() }, within)
            }
            entry<MemoryKey>(metadata = ListDetailSceneStrategy.detailPane()) { key ->
                detail(OpenCollection.Memory(key.id), { back() }, within)
            }
            entry<TagsKey>(metadata = ListDetailSceneStrategy.detailPane()) {
                detail(OpenCollection.Tags, { back() }, within)
            }
            entry<TagKey>(metadata = ListDetailSceneStrategy.detailPane()) { key ->
                detail(OpenCollection.Tag(key.id), { back() }, within)
            }
            entry<PlacesKey>(metadata = ListDetailSceneStrategy.detailPane()) {
                detail(OpenCollection.Places, { back() }, within)
            }
            entry<MapPhotosKey>(metadata = ListDetailSceneStrategy.detailPane()) { key ->
                MapSelection.decode(key.selection)?.let { detail(OpenCollection.MapPhotos(it), { back() }, within) }
            }
            entry<PeopleKey>(metadata = ListDetailSceneStrategy.detailPane()) {
                detail(OpenCollection.People, { back() }, within)
            }
            entry<PersonKey>(metadata = ListDetailSceneStrategy.detailPane()) { key ->
                detail(OpenCollection.Person(key.id), { back() }, within)
            }
            entry<SmartAlbumsKey>(metadata = ListDetailSceneStrategy.detailPane()) {
                detail(OpenCollection.SmartAlbums, { back() }, within)
            }
            entry<SmartAlbumKey>(metadata = ListDetailSceneStrategy.detailPane()) { key ->
                detail(OpenCollection.SmartAlbum(key.id), { back() }, within)
            }
            entry<InsightsKey>(metadata = ListDetailSceneStrategy.detailPane()) {
                detail(OpenCollection.Insights, { back() }, within)
            }
            entry<StickersKey>(metadata = ListDetailSceneStrategy.detailPane()) {
                detail(OpenCollection.Stickers, { back() }, within)
            }
            entry<FamilyReviewKey>(metadata = ListDetailSceneStrategy.detailPane()) {
                detail(OpenCollection.FamilyReview, { back() }, within)
            }
            entry<FamilyOptionsKey>(metadata = ListDetailSceneStrategy.detailPane()) {
                detail(OpenCollection.FamilyOptions, { back() }, within)
            }
            entry<InsightsPhotosKey>(metadata = ListDetailSceneStrategy.detailPane()) { key ->
                detail(OpenCollection.InsightsPhotos(key.filter, key.title), { back() }, within)
            }
        },
    )
}

/** Next to the list until a collection is chosen. */
@Composable
private fun CollectionsPlaceholder() {
    StateMessage(icon = Icons.Outlined.Collections, title = stringResource(R.string.collections_choose))
}
