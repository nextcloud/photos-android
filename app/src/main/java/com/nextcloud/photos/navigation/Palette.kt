/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.navigation

import android.content.res.Resources
import android.view.KeyEvent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoAwesomeMotion
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation3.runtime.NavKey
import com.nextcloud.photos.R
import com.nextcloud.photos.core.domain.search.CommandPalette
import com.nextcloud.photos.core.model.FolderView
import com.nextcloud.photos.core.model.MapSelection
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.ui.KeyBinding
import com.nextcloud.photos.core.ui.KeyMap
import com.nextcloud.photos.feature.library.search.CommandPaletteViewModel
import com.nextcloud.photos.home.MainTab
import com.nextcloud.photos.home.OpenCollection

/**
 * The places of the app the command palette goes to (SPEC §7.7, as iOS `PaletteDestinations`), with other words people
 * use for them (English, as typed; the titles are matched in the user's language). [available] says whether the
 * server offers it.
 */
enum class PaletteDestination(
    val title: Int,
    val icon: ImageVector,
    val keywords: List<String> = emptyList(),
    val available: (ServerFeatures?) -> Boolean = { true },
) {
    LIBRARY(R.string.tab_library, Icons.Outlined.PhotoLibrary, listOf("all photos", "timeline", "home")),
    PHOTOS(R.string.collection_photos, Icons.Outlined.Image, listOf("pictures", "images")),
    VIDEOS(R.string.collection_videos, Icons.Outlined.Videocam, listOf("movies", "clips")),
    FAVORITES(R.string.collection_favorites, Icons.Outlined.FavoriteBorder, listOf("favorites", "loved", "hearts")),
    MEMORIES(R.string.collections_memories, Icons.Outlined.AutoAwesome, listOf("for you", "on this day", "trips")),
    MAP(R.string.palette_map, Icons.Outlined.Map, listOf("world", "places", "locations")),
    ALBUMS(R.string.palette_albums, Icons.Outlined.Collections, listOf("collections")),
    SMART_ALBUMS(
        R.string.collections_smart_albums,
        Icons.Outlined.AutoAwesomeMotion,
        listOf("saved searches", "filters"),
    ),
    PEOPLE(R.string.collections_people, Icons.Outlined.People, listOf("faces", "persons"), { it?.recognize == true }),
    PLACES(R.string.collections_places, Icons.Outlined.Place, listOf("locations", "cities", "countries")),
    TAGS(
        R.string.collections_tags,
        Icons.AutoMirrored.Outlined.Label,
        listOf("labels", "keywords"),
        { it?.systemTags == true },
    ),
    FOLDERS(R.string.collections_folders, Icons.Outlined.Folder, listOf("files", "directories"), {
        it?.photosDav == true
    }),
    SHARED_WITH_YOU(
        R.string.collections_shared_with_you,
        Icons.Outlined.FolderShared,
        listOf("received", "shared"),
        { it?.photosDav == true },
    ),
    ARCHIVE(R.string.collections_archive, Icons.Outlined.Inventory2, listOf("hidden", "archived")),
    RECENTLY_DELETED(
        R.string.collections_recently_deleted,
        Icons.Outlined.Delete,
        listOf("trash", "bin", "deleted", "restore"),
        { it?.trashbin == true },
    ),
    CLEAN_UP(
        R.string.collections_clean_up,
        Icons.Outlined.CleaningServices,
        listOf("duplicates", "copies", "similar", "large videos", "screenshots", "free space"),
    ),
    INSIGHTS(
        R.string.collections_insights,
        Icons.Outlined.Insights,
        listOf("camera", "lenses", "statistics", "stats", "exif", "focal length"),
    ),
    SEARCH(R.string.tab_search, Icons.Outlined.Search, listOf("find")),
    BACKUP(R.string.palette_backup, Icons.Outlined.Backup, listOf("upload", "camera roll", "auto upload", "sync")),
    BACKUP_SETTINGS(
        R.string.palette_backup_settings,
        Icons.Outlined.Backup,
        listOf("settings", "folders", "auto upload"),
    ),
    FREE_UP(R.string.palette_free_up, Icons.Outlined.CleaningServices, listOf("storage", "clean up", "space")),
    UPLOADS(R.string.palette_uploads, Icons.Outlined.CloudUpload, listOf("transfers", "progress")),
    SETTINGS(R.string.settings, Icons.Outlined.Settings, listOf("preferences", "options")),
    ACCOUNTS(R.string.accounts, Icons.Outlined.ManageAccounts, listOf("login", "logout", "sign in", "server")),
    STORAGE(R.string.palette_storage, Icons.Outlined.Storage, listOf("cache", "offline", "space")),
    NOTIFICATIONS(
        R.string.palette_notifications,
        Icons.Outlined.Notifications,
        listOf("push", "alerts"),
        { it?.notifications == true },
    ),
    ABOUT(R.string.palette_about, Icons.Outlined.Info, listOf("version", "licences", "licenses")),
}

/** The palette's commands (iOS `CommandPalette.Command` without the ones on a selection). */
enum class PaletteCommand(
    val id: String,
    val title: Int,
    val icon: ImageVector,
    val keywords: List<String> = emptyList(),
    val available: (ServerFeatures?) -> Boolean = { true },
) {
    UPLOAD("upload", R.string.palette_upload, Icons.Outlined.Upload, listOf("import", "add photos")),
    NEW_ALBUM("newAlbum", R.string.palette_new_album, Icons.Outlined.CreateNewFolder, listOf("create"), {
        it?.photosDav == true
    }),
    SYNC_NOW(
        CommandPaletteViewModel.SYNC_NOW,
        R.string.palette_sync_now,
        Icons.Outlined.Sync,
        listOf("refresh", "reload"),
    ),
}

/**
 * The palette's fixed entries: the places of the app and the commands the server allows; "Free up space" only while
 * backup runs ([backup]), as in Storage.
 */
fun paletteItems(features: ServerFeatures?, backup: Boolean, resources: Resources): List<CommandPalette.Item> =
    PaletteDestination.entries.filter {
        it.available(features) && (backup || it != PaletteDestination.FREE_UP)
    }.map { destination ->
        CommandPalette.Item(
            id = "go:${destination.name.lowercase()}",
            title = resources.getString(destination.title),
            kind = CommandPalette.Kind.DESTINATION,
            action = CommandPalette.Action.Go(destination.name),
            keywords = destination.keywords,
        )
    } + PaletteCommand.entries.filter { it.available(features) }.map { command ->
        CommandPalette.Item(
            id = "command:${command.id}",
            title = resources.getString(command.title),
            kind = CommandPalette.Kind.COMMAND,
            action = CommandPalette.Action.Command(command.id),
            keywords = command.keywords,
        )
    }

/** The symbol of a fixed entry. */
fun paletteIcon(item: CommandPalette.Item): ImageVector? = when (val action = item.action) {
    is CommandPalette.Action.Go -> PaletteDestination.entries.firstOrNull { it.name == action.destination }?.icon
    is CommandPalette.Action.Command -> PaletteCommand.entries.firstOrNull { it.id == action.command }?.icon
    else -> null
}

/** Ctrl+K opens the palette everywhere (as ⌘K on iOS). */
val paletteKeys = KeyMap(listOf(KeyBinding(Unit, KeyEvent.KEYCODE_K, ctrl = true)))

/**
 * Goes where a palette entry leads, from the Library's root as a link does ([openLink]): a tab, a collection, or a
 * screen over the app. Commands (also those on the selection) are the caller's; a search was handed to the Search tab
 * already.
 */
@Suppress("CyclomaticComplexMethod") // one branch per place of the app
fun MutableList<NavKey>.openPalette(
    action: CommandPalette.Action,
    onTab: (MainTab) -> Unit,
    onCollection: (OpenCollection) -> Unit,
) {
    if (action is CommandPalette.Action.Command || action.needsSelection) return
    while (size > 1) removeAt(lastIndex)
    val collection: (OpenCollection) -> Unit = {
        onTab(MainTab.COLLECTIONS)
        onCollection(it)
    }
    when (action) {
        is CommandPalette.Action.OpenAlbum -> collection(OpenCollection.Album(action.id))

        is CommandPalette.Action.OpenSmartAlbum -> collection(OpenCollection.SmartAlbum(action.id))

        is CommandPalette.Action.OpenPerson -> collection(OpenCollection.Person(action.id))

        is CommandPalette.Action.OpenPlace -> collection(OpenCollection.MapPhotos(MapSelection.OfPlace(action.name)))

        is CommandPalette.Action.OpenTag -> collection(OpenCollection.Tag(action.id))

        is CommandPalette.Action.Search -> onTab(MainTab.SEARCH)

        is CommandPalette.Action.Go -> go(PaletteDestination.valueOf(action.destination), onTab, collection)

        is CommandPalette.Action.Command, is CommandPalette.Action.OnSelection, is CommandPalette.Action.AddToAlbum,
        is CommandPalette.Action.Rate,
        -> Unit
    }
}

@Suppress("CyclomaticComplexMethod") // one branch per place of the app
private fun MutableList<NavKey>.go(
    destination: PaletteDestination,
    onTab: (MainTab) -> Unit,
    collection: (OpenCollection) -> Unit,
) {
    when (destination) {
        PaletteDestination.LIBRARY -> onTab(MainTab.LIBRARY)
        PaletteDestination.PHOTOS -> collection(OpenCollection.Filter(TimelineFilter.PHOTOS))
        PaletteDestination.VIDEOS -> collection(OpenCollection.Filter(TimelineFilter.VIDEOS))
        PaletteDestination.FAVORITES -> collection(OpenCollection.Filter(TimelineFilter.FAVORITES))
        PaletteDestination.MEMORIES -> collection(OpenCollection.Memories)
        PaletteDestination.MAP -> add(MapRoute())
        PaletteDestination.ALBUMS -> onTab(MainTab.COLLECTIONS)
        PaletteDestination.SMART_ALBUMS -> collection(OpenCollection.SmartAlbums)
        PaletteDestination.PEOPLE -> collection(OpenCollection.People)
        PaletteDestination.PLACES -> collection(OpenCollection.Places)
        PaletteDestination.TAGS -> collection(OpenCollection.Tags)
        PaletteDestination.FOLDERS -> collection(OpenCollection.Folder(FolderView.FOLDERS))
        PaletteDestination.SHARED_WITH_YOU -> collection(OpenCollection.Folder(FolderView.SHARED))
        PaletteDestination.ARCHIVE -> collection(OpenCollection.Archive)
        PaletteDestination.RECENTLY_DELETED -> collection(OpenCollection.RecentlyDeleted)
        PaletteDestination.CLEAN_UP -> collection(OpenCollection.CleanUp)
        PaletteDestination.INSIGHTS -> collection(OpenCollection.Insights)
        PaletteDestination.SEARCH -> onTab(MainTab.SEARCH)
        PaletteDestination.BACKUP -> addAll(listOf(SettingsRoute, BackupScreenRoute))
        PaletteDestination.BACKUP_SETTINGS -> addAll(listOf(SettingsRoute, BackupSettingsRoute))
        PaletteDestination.FREE_UP -> addAll(listOf(SettingsRoute, FreeUpRoute))
        PaletteDestination.UPLOADS -> add(UploadsRoute)
        PaletteDestination.SETTINGS -> add(SettingsRoute)
        PaletteDestination.ACCOUNTS -> addAll(listOf(SettingsRoute, AccountsRoute))
        PaletteDestination.STORAGE -> addAll(listOf(SettingsRoute, StorageRoute))
        PaletteDestination.NOTIFICATIONS -> addAll(listOf(SettingsRoute, NotificationsRoute))
        PaletteDestination.ABOUT -> addAll(listOf(SettingsRoute, AboutRoute))
    }
}
