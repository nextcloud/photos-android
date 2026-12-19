/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.domain.sharing.PublicAlbumLink
import com.nextcloud.photos.core.model.MapSelection
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.ui.video.PreviewBitmaps
import com.nextcloud.photos.feature.albums.AlbumActivityRow
import com.nextcloud.photos.feature.albums.AlbumAddPhotosButton
import com.nextcloud.photos.feature.albums.AlbumCardActions
import com.nextcloud.photos.feature.albums.AlbumCovers
import com.nextcloud.photos.feature.albums.AlbumDialog
import com.nextcloud.photos.feature.albums.AlbumDialogHost
import com.nextcloud.photos.feature.albums.AlbumDropTarget
import com.nextcloud.photos.feature.albums.AlbumHeader
import com.nextcloud.photos.feature.albums.AlbumMenu
import com.nextcloud.photos.feature.albums.AlbumsViewModel
import com.nextcloud.photos.feature.albums.OpenPublicLinkDialog
import com.nextcloud.photos.feature.discover.cleanup.CleanUpRoute
import com.nextcloud.photos.feature.discover.family.FamilyReviewRoute
import com.nextcloud.photos.feature.discover.family.FamilySetupRoute
import com.nextcloud.photos.feature.discover.folders.FolderImages
import com.nextcloud.photos.feature.discover.insights.InsightsRoute
import com.nextcloud.photos.feature.discover.memories.FamilySlots
import com.nextcloud.photos.feature.discover.memories.MemoriesRoute
import com.nextcloud.photos.feature.discover.memories.MemoryCovers
import com.nextcloud.photos.feature.discover.memories.PromptSlots
import com.nextcloud.photos.feature.discover.memories.ThenAndNowSlots
import com.nextcloud.photos.feature.discover.people.PersonCovers
import com.nextcloud.photos.feature.discover.places.MapActions
import com.nextcloud.photos.feature.discover.places.MapLibreTravelMap
import com.nextcloud.photos.feature.discover.places.PhotoMapSurface
import com.nextcloud.photos.feature.discover.places.PlaceCovers
import com.nextcloud.photos.feature.discover.places.PlacesHomeRoute
import com.nextcloud.photos.feature.discover.places.ThenAndNowActions
import com.nextcloud.photos.feature.discover.places.ThenAndNowRoute
import com.nextcloud.photos.feature.discover.places.TravelRoute
import com.nextcloud.photos.feature.discover.tags.TagsRoute
import com.nextcloud.photos.feature.library.ArchiveRoute
import com.nextcloud.photos.feature.library.LibraryRoute
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import com.nextcloud.photos.feature.library.search.SmartAlbumsRoute
import com.nextcloud.photos.feature.library.trash.RecentlyDeletedRoute
import com.nextcloud.photos.feature.library.trash.TrashPreviews
import com.nextcloud.photos.feature.upload.AlbumCardDropTarget
import com.nextcloud.photos.feature.upload.UploadDropTarget
import com.nextcloud.photos.feature.upload.UploadViewModel
import com.nextcloud.photos.feature.upload.rememberAddFromDevice
import com.nextcloud.photos.feature.viewer.stickers.StickerBookRoute

/**
 * The Collections list with the account's albums (AL-1, AL-3): sorted, new album, edit and delete from a card; and the
 * albums shared with the user, which can be left from a card (SH-3). With [adding], photos and videos dropped onto a
 * card go into that album (AL-4, SPEC §7.24).
 */
@Composable
fun CollectionsList(
    onOpen: (OpenCollection) -> Unit,
    online: Boolean,
    actions: @Composable () -> Unit,
    selected: OpenCollection?,
    covers: AlbumCovers,
    adding: AlbumAdding? = null,
    folders: Boolean = false,
    trashbin: Boolean = false,
    tags: Boolean = false,
    people: Boolean = false,
    onOpenPublicAlbum: ((PublicAlbumLink) -> Unit)? = null,
    viewModel: AlbumsViewModel = hiltViewModel(),
) {
    val albums by viewModel.state.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<AlbumDialog?>(null) }
    var openingLink by rememberSaveable { mutableStateOf(false) }
    if (openingLink && onOpenPublicAlbum != null) {
        OpenPublicLinkDialog(
            onOpen = { link ->
                openingLink = false
                onOpenPublicAlbum(link)
            },
            onDismiss = { openingLink = false },
        )
    }
    CollectionsScreen(
        onOpen = onOpen,
        online = online,
        actions = actions,
        selected = selected,
        albums = albums,
        covers = covers,
        trashbin = trashbin,
        tags = tags,
        people = people,
        albumActivity = { AlbumActivityRow(onOpenAlbum = { onOpen(OpenCollection.Album(it)) }) },
        onOpenPublicLink = onOpenPublicAlbum?.let { { openingLink = true } },
        albumActions = AlbumCardActions(
            onNew = { dialog = AlbumDialog.Create },
            onEdit = { dialog = AlbumDialog.Edit(it) },
            onDelete = { dialog = AlbumDialog.Delete(it) },
            onLeave = { dialog = AlbumDialog.Leave(it) },
            onRetry = { viewModel.refresh() },
            onSort = viewModel::setSortOrder,
        ),
        folders = folders,
        albumDrops = adding?.let { add ->
            AlbumDropTarget { album, card ->
                AlbumCardDropTarget(
                    albumId = album.id,
                    onOwnPhotos = { ids -> add.onAddOwn(album.id, ids) },
                    viewModel = add.uploads,
                    content = card,
                )
            }
        } ?: AlbumDropTarget.None,
    )
    AlbumDialogHost(
        dialog = dialog,
        onDismiss = { dialog = null },
        // A new album opens, ready for photos.
        onCreated = { onOpen(OpenCollection.Album(it)) },
        viewModel = viewModel,
    )
}

/**
 * A collection's or an album's photos next to or instead of the list (SPEC §6.1, AL-2). With [adding] (servers with
 * albums), an album has "Add photos" from the library or the device, and photos and videos dropped onto it are uploaded
 * into it, this app's own photos added to it (AL-4, SPEC §7.24).
 */
@Suppress("CyclomaticComplexMethod") // one branch per kind of collection
@Composable
fun CollectionDetail(
    open: OpenCollection,
    images: TileImageLoader,
    onOpenPhoto: (fileId: Long, albumId: Long?, folder: String?) -> Unit,
    onBack: () -> Unit,
    onLogIn: () -> Unit,
    onAddToAlbum: ((List<Long>) -> Unit)?,
    adding: AlbumAdding? = null,
    covers: AlbumCovers = AlbumCovers.None,
    onShareViaNextcloud: ((fileId: Long) -> Unit)? = null,
    onOpen: (OpenCollection) -> Unit = {},
    folderImages: FolderImages = FolderImages.None,
    onShareFolder: ((fileId: Long, name: String) -> Unit)? = null,
    onShareLink: ((List<Long>) -> Unit)? = null,
    onOpenArchived: (fileId: Long) -> Unit = {},
    trashPreviews: TrashPreviews = TrashPreviews.None,
    memoryCovers: MemoryCovers = MemoryCovers.None,
    memoryActions: MemoryDetailActions? = null,
    onEditTags: ((List<Long>) -> Unit)? = null,
    onOpenTagged: (fileId: Long, tagId: Long) -> Unit = { _, _ -> },
    places: PlacesSlots? = null,
    personCovers: PersonCovers = PersonCovers.None,
    onOpenPersonPhoto: (fileId: Long, personId: Long) -> Unit = { _, _ -> },
    onOpenSmartAlbumPhoto: (fileId: Long, smartAlbumId: String) -> Unit = { _, _ -> },
    onOpenInsightsPhoto: (fileId: Long, filter: String) -> Unit = { _, _ -> },
    onOpenFreeUp: (canFreeUp: Boolean) -> Unit = {},
) {
    when (open) {
        // The sticker book (SPEC §8).
        OpenCollection.Stickers -> StickerBookRoute(onBack = onBack)

        // The family library (SPEC §8): its suggestions from the card in Memories, and its options.
        OpenCollection.FamilyReview -> FamilyReviewRoute(
            thumbnails = places?.covers ?: PlaceCovers.None,
            onBack = onBack,
            onOptions = { onOpen(OpenCollection.FamilyOptions) },
        )

        OpenCollection.FamilyOptions -> FamilySetupRoute(covers = personCovers, onBack = onBack)

        // Insights (SPEC §7.8); a bar's photos open on top of it, in the library's grid.
        OpenCollection.Insights -> InsightsRoute(
            onOpen = { filter, title -> onOpen(OpenCollection.InsightsPhotos(filter.encode(), title)) },
            onBack = onBack,
        )

        is OpenCollection.InsightsPhotos -> InsightsPhotosDetail(
            filter = open.filter,
            title = open.title,
            images = images,
            onOpenPhoto = { onOpenInsightsPhoto(it, open.filter) },
            onBack = onBack,
            onLogIn = onLogIn,
            onAddToAlbum = onAddToAlbum,
            onShareViaNextcloud = onShareViaNextcloud,
            onShareLink = onShareLink,
        )

        OpenCollection.SmartAlbums -> SmartAlbumsRoute(
            onOpen = { onOpen(OpenCollection.SmartAlbum(it.id)) },
            onBack = onBack,
        )

        is OpenCollection.SmartAlbum -> SmartAlbumDetail(
            id = open.id,
            images = images,
            onOpenPhoto = { onOpenSmartAlbumPhoto(it, open.id) },
            onBack = onBack,
            onLogIn = onLogIn,
            onAddToAlbum = onAddToAlbum,
            onShareViaNextcloud = onShareViaNextcloud,
            onShareLink = onShareLink,
        )

        OpenCollection.People, is OpenCollection.Person -> PersonCollection(
            open = open,
            images = images,
            covers = personCovers,
            onOpen = onOpen,
            onOpenPhoto = onOpenPersonPhoto,
            onBack = onBack,
            onLogIn = onLogIn,
            actions = TagGridActions(onAddToAlbum, onShareViaNextcloud, onShareLink, onEditTags),
        )

        OpenCollection.Tags, is OpenCollection.Tag -> TagCollection(
            open = open,
            images = images,
            folderImages = folderImages,
            onOpen = onOpen,
            onOpenTagged = onOpenTagged,
            onBack = onBack,
            onLogIn = onLogIn,
            actions = TagGridActions(onAddToAlbum, onShareViaNextcloud, onShareLink, onEditTags),
        )

        // Places (SPEC §7.8): the map and the places; a place, a marker or "Photos in this area" opens on top.
        OpenCollection.Places -> if (places != null) {
            PlacesHomeRoute(
                surface = places.surface,
                covers = places.covers,
                mapActions = MapActions(
                    onOpenPhoto = { fileId, area -> places.onOpenPhoto(fileId, MapSelection.OfArea(area)) },
                    onOpenArea = { onOpen(OpenCollection.MapPhotos(MapSelection.OfArea(it))) },
                ),
                onOpenPlace = { onOpen(OpenCollection.MapPhotos(MapSelection.OfPlace(it.name))) },
                onBack = onBack,
                onOpenThenAndNow = { onOpen(OpenCollection.ThenAndNow(it)) },
                onOpenTravel = { onOpen(OpenCollection.Travel()) },
            )
        }

        // The travel map (SPEC §7.8, as iOS §15.6): a place's or a trip's photos open as the area grid on top.
        is OpenCollection.Travel -> if (places != null) {
            TravelRoute(
                surface = MapLibreTravelMap,
                covers = places.covers,
                countries = open.countries,
                onOpenArea = { onOpen(OpenCollection.MapPhotos(MapSelection.OfArea(it))) },
                onOpenCountries = { onOpen(OpenCollection.Travel(countries = true)) },
                onBack = onBack,
                onOpenCountry = { onOpen(OpenCollection.MapPhotos(it)) },
            )
        }

        // "Then and now" (SPEC §7.8, as iOS §15.6): a spot opens on top; a year's photo opens in the viewer.
        is OpenCollection.ThenAndNow -> if (places != null) {
            ThenAndNowRoute(
                spotId = open.spot,
                covers = places.covers,
                bitmaps = places.bitmaps,
                actions = ThenAndNowActions(
                    onOpenSpot = { onOpen(OpenCollection.ThenAndNow(it)) },
                    onOpenPhoto = { fileId, area -> places.onOpenPhoto(fileId, MapSelection.OfArea(area)) },
                    onOpenArea = { onOpen(OpenCollection.MapPhotos(MapSelection.OfArea(it))) },
                ),
                onBack = onBack,
            )
        }

        is OpenCollection.MapPhotos -> MapPhotosDetail(
            selection = open.selection,
            images = images,
            onOpenPhoto = { places?.onOpenPhoto?.invoke(it, open.selection) },
            onBack = onBack,
            onLogIn = onLogIn,
            onAddToAlbum = onAddToAlbum,
            onShareViaNextcloud = onShareViaNextcloud,
            onShareLink = onShareLink,
        )

        OpenCollection.Archive -> ArchiveRoute(
            images = images,
            onOpenPhoto = onOpenArchived,
            onBack = onBack,
            onLogIn = onLogIn,
            onAddToAlbum = onAddToAlbum,
            onShareViaNextcloud = onShareViaNextcloud,
        )

        // Clean up (SPEC §7.15); a section opens on top of it.
        OpenCollection.CleanUp, is OpenCollection.CleanUpPart -> CleanUpRoute(
            section = (open as? OpenCollection.CleanUpPart)?.section,
            previews = folderImages,
            onOpenSection = { onOpen(OpenCollection.CleanUpPart(it)) },
            onBack = onBack,
            onOpenFreeUp = onOpenFreeUp,
        )

        OpenCollection.RecentlyDeleted -> RecentlyDeletedRoute(
            previews = trashPreviews,
            onBack = onBack,
            onLogIn = onLogIn,
        )

        // Collections › Memories (SPEC §7.12); a memory opens on top of it.
        OpenCollection.Memories -> MemoriesRoute(
            covers = memoryCovers,
            onOpen = { onOpen(OpenCollection.Memory(it.id)) },
            onPlay = { memory -> memoryActions?.onPlay?.invoke(memory) },
            onBack = onBack,
            onOpenYear = memoryActions?.onOpenYear,
            prompts = places?.let { slots -> PromptSlots(slots.covers) { onOpen(OpenCollection.Album(it)) } },
            family = places?.let { slots -> FamilySlots(slots.covers) { onOpen(OpenCollection.FamilyReview) } },
            thenAndNow = places?.let { slots ->
                ThenAndNowSlots(
                    covers = slots.covers,
                    onOpenSpot = { onOpen(OpenCollection.ThenAndNow(it)) },
                    onSeeAll = { onOpen(OpenCollection.ThenAndNow()) },
                )
            },
            people = personCovers,
        )

        is OpenCollection.Memory -> if (memoryActions != null) {
            MemoryDetail(open.id, images, memoryCovers, memoryActions, onBack = onBack, onLogIn = onLogIn)
        }

        is OpenCollection.Folder -> FolderDetail(
            open = open,
            images = images,
            folderImages = folderImages,
            onOpenPhoto = { onOpenPhoto(it, null, open.path) },
            onOpen = onOpen,
            onBack = onBack,
            onLogIn = onLogIn,
            onAddToAlbum = onAddToAlbum,
            onShareViaNextcloud = onShareViaNextcloud,
            onShareFolder = onShareFolder,
            uploads = adding?.uploads,
            onEditTags = onEditTags,
        )

        is OpenCollection.Filter -> LibraryRoute(
            images = images,
            onOpenPhoto = { onOpenPhoto(it, null, null) },
            fixedFilter = open.filter,
            onBack = onBack,
            onLogIn = onLogIn,
            onAddToAlbum = onAddToAlbum,
            onShareViaNextcloud = onShareViaNextcloud,
            onShareLink = onShareLink,
            onEditTags = onEditTags,
        )

        is OpenCollection.Album -> {
            val albums: AlbumsViewModel = hiltViewModel()
            // The launcher's recent albums (SPEC §7.23).
            LaunchedEffect(open.id) { albums.opened(open.id) }
            val fromDevice = adding?.let { rememberAddFromDevice(it.uploads) }
            val album = @Composable {
                LibraryRoute(
                    images = images,
                    onOpenPhoto = { onOpenPhoto(it, open.id, null) },
                    onBack = onBack,
                    onLogIn = onLogIn,
                    album = open.id,
                    albumActions = {
                        if (adding != null && fromDevice != null) {
                            AlbumAddPhotosButton(
                                onFromLibrary = { adding.onPickPhotos(open.id) },
                                onFromDevice = { fromDevice(open.id) },
                            )
                        }
                        AlbumMenu(open.id, onDeleted = onBack)
                    },
                    onAddPhotos = adding?.let { { it.onPickPhotos(open.id) } },
                    onAddToAlbum = onAddToAlbum,
                    onShareLink = onShareLink,
                    albumHeader = { AlbumHeader(it, covers) },
                    onUseAsCover = albums::setCover,
                    onShareViaNextcloud = onShareViaNextcloud,
                    onEditTags = onEditTags,
                )
            }
            if (adding == null) {
                album()
            } else {
                UploadDropTarget(
                    albumId = open.id,
                    onOwnPhotos = { ids -> adding.onAddOwn(open.id, ids) },
                    viewModel = adding.uploads,
                    content = album,
                )
            }
        }
    }
}

/** What Places needs from the app (SPEC §7.8): the map, the covers, and the viewer for a place's or area's photo. */
class PlacesSlots(
    val surface: PhotoMapSurface,
    val covers: PlaceCovers,
    val onOpenPhoto: (fileId: Long, selection: MapSelection) -> Unit,
    /** Previews as bitmaps for the videos made on the device (the time-lapse's "Export video…"). */
    val bitmaps: PreviewBitmaps? = null,
)

/**
 * Adding photos to an album (AL-4): files from the device or dropped from other apps are uploaded by [uploads] (into
 * the album), this app's own photos added by [onAddOwn], and [onPickPhotos] opens the picker over the library.
 */
class AlbumAdding(
    val uploads: UploadViewModel,
    val onAddOwn: (albumId: Long, fileIds: List<Long>) -> Unit,
    val onPickPhotos: (albumId: Long) -> Unit,
)

/** What a memory's screen can do beyond its grid (ME-4); the app provides it, the features don't know each other. */
@Suppress("LongParameterList") // one per action of the memory's screen
class MemoryDetailActions(
    val onOpenPhoto: (fileId: Long, memoryId: String) -> Unit,
    val onPlay: (Memory) -> Unit,
    /** "Show on TV": the slideshow on a Chromecast (gplay only, SPEC §7.12); null without Cast. */
    val onShowOnTv: ((Memory) -> Unit)? = null,
    /** "Export video…": the memory's film rendered as a video (SPEC §8, as iOS MF-2). */
    val onExportVideo: ((Memory) -> Unit)? = null,
    /** "Save as album": the server has albums. */
    val canSaveAsAlbum: Boolean,
    /** "Share as link…" with the memory's photos and name; null where links can't be made. */
    val onShareLink: ((fileIds: List<Long>, title: String) -> Unit)?,
    val onAddToAlbum: ((List<Long>) -> Unit)? = null,
    val onShareViaNextcloud: ((Long) -> Unit)? = null,
    val onSelectionShareLink: ((List<Long>) -> Unit)? = null,
    /** A year's review (SPEC §8): its cards, from the Memories screen. */
    val onOpenYear: ((Int) -> Unit)? = null,
)

/** What a tag's grid offers besides its photos (the app's sheets and screens). */
class TagGridActions(
    val onAddToAlbum: ((List<Long>) -> Unit)?,
    val onShareViaNextcloud: ((fileId: Long) -> Unit)?,
    val onShareLink: ((List<Long>) -> Unit)?,
    val onEditTags: ((List<Long>) -> Unit)?,
)

/** The Tags view (TG-1), or a tag's photos in the library's grid (TG-3). */
@Composable
private fun TagCollection(
    open: OpenCollection,
    images: TileImageLoader,
    folderImages: FolderImages,
    onOpen: (OpenCollection) -> Unit,
    onOpenTagged: (fileId: Long, tagId: Long) -> Unit,
    onBack: () -> Unit,
    onLogIn: () -> Unit,
    actions: TagGridActions,
) {
    if (open is OpenCollection.Tag) {
        LibraryRoute(
            images = images,
            onOpenPhoto = { onOpenTagged(it, open.id) },
            onBack = onBack,
            onLogIn = onLogIn,
            onAddToAlbum = actions.onAddToAlbum,
            onShareViaNextcloud = actions.onShareViaNextcloud,
            onShareLink = actions.onShareLink,
            tag = open.id,
            onEditTags = actions.onEditTags,
        )
    } else {
        TagsRoute(images = folderImages, onOpen = {
            onOpen(OpenCollection.Tag(it.id))
        }, onBack = onBack, onLogIn = onLogIn)
    }
}
