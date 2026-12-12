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

/** Settings › Set up a TV: scan the TV app's login code and allow it in the browser (SPEC §9). */
@Serializable
data object TvSetupRoute : Route

@Serializable
data object AccountsRoute : Route

@Serializable
data object TimelineFoldersRoute : Route

@Serializable
data object ServerInfoRoute : Route

/** The family library's suggestions, from its card in Memories (SPEC §8). */
@Serializable
data object FamilyReviewRoute : Route

/** Settings › Family library (SPEC §8). */
@Serializable
data object FamilyLibraryRoute : Route

/** Settings › Notifications (SPEC §7.21). */
@Serializable
data object NotificationsRoute : Route

/** Settings › Storage (SPEC §7.19). */
@Serializable
data object StorageRoute : Route

@Serializable
data object AboutRoute : Route

@Serializable
data object LicensesRoute : Route

/** "Back up the photos of this phone?" after the first login (SPEC §7.18.1). */
@Serializable
data object BackupSetupRoute : Route

/** Settings › Backup (SPEC §7.18.2). */
@Serializable
data object BackupSettingsRoute : Route

/** The backup screen (SPEC §7.18.6). */
@Serializable
data object BackupScreenRoute : Route

/** "Not backed up yet" of the backup screen (SPEC §7.18.6). */
@Serializable
data object NotBackedUpListRoute : Route

/** "Free up space on this phone" (SPEC §7.18.8). */
@Serializable
data object FreeUpRoute : Route

/** A device photo that is not backed up yet (SPEC §7.18.7), by its MediaStore `_ID`. */
@Serializable
data class DevicePhotoRoute(val mediaStoreId: Long) : Route

/** Settings of one device folder; [folderKey] is the feature's `folderKey(volume, relativePath)`. */
@Serializable
data class BackupFolderRoute(val folderKey: String) : Route

/** The transfers view (SPEC §7.17). */
@Serializable
data object UploadsRoute : Route

@Serializable
data class ViewerRoute(
    val fileId: Long,
    val albumId: Long? = null,
    val folder: String? = null,
    val archive: Boolean = false,
    val memory: String? = null,
    val tag: Long? = null,
    /** A place's or a map area's photos it pages through (MP-1, MP-2, `MapSelection.encode`). */
    val map: String? = null,
    /** A person's photos it pages through (PE-3), by Recognize's cluster id. */
    val person: Long? = null,
    /** A search's results it pages through (SR-2), its chips as `SearchFilter.encode` gives them. */
    val search: String? = null,
    /** A smart album's photos it pages through (SR-5), by its id. */
    val smartAlbum: String? = null,
    /** The photos of a bar of Insights it pages through (SPEC §7.8), as `InsightsFilter.encode` gives them. */
    val insights: String? = null,
) : Route

/** All memories, from "All memories" in the Library's strip (SPEC §7.12). */
@Serializable
data object AllMemoriesRoute : Route

/** A memory, from a card of the Library's strip (ME-4). */
@Serializable
data class MemoryRoute(val id: String) : Route

/** A year in review's cards (SPEC §8, as iOS §15.1 MF-3). */
@Serializable
data class YearInReviewRoute(val year: Int) : Route

/**
 * A memory's slideshow (ME-4), over the screen it was started from; [tv]: "Show on TV" (Cast) opens its picker;
 * [export]: "Export video…" of the memory's menu, the film's export at once.
 */
@Serializable
data class SlideshowRoute(val memoryId: String, val tv: Boolean = false, val export: Boolean = false) : Route

/**
 * "Share via Nextcloud" (SH-7): the android-common share screen for one file or folder (FS-1, its [name]), over the
 * screen it was opened from.
 */
@Serializable
data class ShareViaNextcloudRoute(val fileId: Long, val name: String? = null) : Route

/** A public album (SH-6) by its link, without an account, over the screen it was opened from. */
@Serializable
data class PublicAlbumRoute(val serverUrl: String, val token: String) : Route

/** Settings › Partner sharing (SH-8): folders others shared with the user, shown in the Library. */
@Serializable
data object PartnerSharingRoute : Route

/** "Add photos" inside an album (AL-4): the library's own photos that are not in [albumId] yet, to pick. */
@Serializable
data class AddPhotosRoute(val albumId: Long) : Route

/** The map of Places (MP-1), at a photo's location when opened from the info pane (MP-2). */
@Serializable
data class MapRoute(val latitude: Double? = null, val longitude: Double? = null) : Route

/** The photos of a place or of an area of the map (MP-1, MP-2), opened from [MapRoute]; `MapSelection.encode`. */
@Serializable
data class MapPhotosRoute(val selection: String) : Route

/** 2–4 photos side by side (SPEC §7.8), over the grid or the viewer. */
@Serializable
data class CompareRoute(val fileIds: List<Long>) : Route

/** "Make sticker pack" for a named person (SPEC §8). */
@Serializable
data class StickerPackRoute(val person: String) : Route

/** "Through the years" of a named person (SPEC §8, as iOS §16.6). */
@Serializable
data class ThroughTheYearsRoute(val person: String) : Route

/** "Make sticker" for a photo (SPEC §8). */
@Serializable
data class StickerRoute(val fileId: Long) : Route

/** The collage editor (SPEC §8): selected photos, an album's ([albumId]) or a memory's ([memoryId]) as a card. */
@Serializable
data class CollageRoute(
    val fileIds: List<Long> = emptyList(),
    val albumId: Long? = null,
    val memoryId: String? = null,
) : Route

/** The postcard editor for a photo (SPEC §8). */
@Serializable
data class PostcardRoute(val fileId: Long) : Route

/** The photo editor (SPEC §7.16), over the viewer. */
@Serializable
data class EditorRoute(val fileId: Long) : Route
