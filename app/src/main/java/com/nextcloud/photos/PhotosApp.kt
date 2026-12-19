/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos

import android.content.res.Resources
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import com.nextcloud.photos.backup.DevicePhotoRoute
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.domain.backup.BackupSummary
import com.nextcloud.photos.core.domain.places.ThenAndNow
import com.nextcloud.photos.core.domain.search.CommandPalette
import com.nextcloud.photos.core.domain.sharing.PublicAlbumLink
import com.nextcloud.photos.core.domain.sharing.PublicAlbumLinks
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.DeviceMediaIds
import com.nextcloud.photos.core.model.FolderLocation
import com.nextcloud.photos.core.model.MapSelection
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MetadataEditMode
import com.nextcloud.photos.core.model.PersonCover
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.ui.CloseInBackground
import com.nextcloud.photos.core.ui.CollageLauncher
import com.nextcloud.photos.core.ui.CollageSource
import com.nextcloud.photos.core.ui.CompareLauncher
import com.nextcloud.photos.core.ui.HiddenInRecents
import com.nextcloud.photos.core.ui.KeyShortcuts
import com.nextcloud.photos.core.ui.LocalCollageLauncher
import com.nextcloud.photos.core.ui.LocalCompareLauncher
import com.nextcloud.photos.core.ui.LocalCovered
import com.nextcloud.photos.core.ui.LocalMetadataEditLauncher
import com.nextcloud.photos.core.ui.LocalPaletteSelections
import com.nextcloud.photos.core.ui.LocalPostcardLauncher
import com.nextcloud.photos.core.ui.LocalStickerLauncher
import com.nextcloud.photos.core.ui.LocalStickerPackLauncher
import com.nextcloud.photos.core.ui.LocalThroughTheYearsLauncher
import com.nextcloud.photos.core.ui.LocalTileLocators
import com.nextcloud.photos.core.ui.LocalWallpaperRotation
import com.nextcloud.photos.core.ui.MetadataEditLauncher
import com.nextcloud.photos.core.ui.PaletteSelections
import com.nextcloud.photos.core.ui.PostcardLauncher
import com.nextcloud.photos.core.ui.StickerLauncher
import com.nextcloud.photos.core.ui.StickerPackLauncher
import com.nextcloud.photos.core.ui.ThroughTheYearsLauncher
import com.nextcloud.photos.core.ui.TileLocators
import com.nextcloud.photos.demo.LocalComposeGrid
import com.nextcloud.photos.feature.albums.AddToAlbumSheet
import com.nextcloud.photos.feature.albums.AlbumDialog
import com.nextcloud.photos.feature.albums.AlbumDialogHost
import com.nextcloud.photos.feature.albums.AlbumMessages
import com.nextcloud.photos.feature.albums.AlbumsViewModel
import com.nextcloud.photos.feature.albums.OpenPublicLinkDialog
import com.nextcloud.photos.feature.albums.PublicAlbumScreenRoute
import com.nextcloud.photos.feature.albums.QuickShareSheet
import com.nextcloud.photos.feature.albums.albumSharingAvailable
import com.nextcloud.photos.feature.discover.family.FamilySetupRoute
import com.nextcloud.photos.feature.discover.memories.FamilySlots
import com.nextcloud.photos.feature.discover.memories.MemoriesStripRoute
import com.nextcloud.photos.feature.discover.memories.PromptSlots
import com.nextcloud.photos.feature.discover.people.FaceCover
import com.nextcloud.photos.feature.discover.places.MapActions
import com.nextcloud.photos.feature.discover.places.MapLibrePhotoMap
import com.nextcloud.photos.feature.discover.places.PhotoMapRoute
import com.nextcloud.photos.feature.discover.tags.TagPickerSheet
import com.nextcloud.photos.feature.library.AlbumPickerRoute
import com.nextcloud.photos.feature.library.LibraryRoute
import com.nextcloud.photos.feature.library.grid.LocalLazyGridTiles
import com.nextcloud.photos.feature.library.search.CommandPaletteDialog
import com.nextcloud.photos.feature.library.search.PaletteSelectionState
import com.nextcloud.photos.feature.library.search.SearchRoute
import com.nextcloud.photos.feature.organize.MetadataEditSheet
import com.nextcloud.photos.feature.settings.LicensesScreen
import com.nextcloud.photos.feature.sharing.NextcloudShareRoute
import com.nextcloud.photos.feature.upload.UploadActions
import com.nextcloud.photos.feature.upload.UploadDropTarget
import com.nextcloud.photos.feature.upload.UploadEvents
import com.nextcloud.photos.feature.upload.UploadSheetHost
import com.nextcloud.photos.feature.upload.UploadViewModel
import com.nextcloud.photos.feature.viewer.FaceImage
import com.nextcloud.photos.feature.viewer.LocalFaceImage
import com.nextcloud.photos.feature.viewer.film.MemoryFilmRoute
import com.nextcloud.photos.feature.viewer.slideshow.MemorySlideshowRoute
import com.nextcloud.photos.home.AlbumAdding
import com.nextcloud.photos.home.CollectionDetail
import com.nextcloud.photos.home.CollectionsList
import com.nextcloud.photos.home.CollectionsPane
import com.nextcloud.photos.home.GuestModeHostViewModel
import com.nextcloud.photos.home.GuestModeScreen
import com.nextcloud.photos.home.HomeScreen
import com.nextcloud.photos.home.MainTab
import com.nextcloud.photos.home.MainTabs
import com.nextcloud.photos.home.MapPhotosDetail
import com.nextcloud.photos.home.MemoryDetail
import com.nextcloud.photos.home.MemoryDetailActions
import com.nextcloud.photos.home.OpenCollection
import com.nextcloud.photos.home.PlacesSlots
import com.nextcloud.photos.images.PhotoEditsViewModel
import com.nextcloud.photos.images.ViewerOpenTrace
import com.nextcloud.photos.images.deviceThumbnail
import com.nextcloud.photos.images.locationMap
import com.nextcloud.photos.images.rememberAlbumCovers
import com.nextcloud.photos.images.rememberEditorImages
import com.nextcloud.photos.images.rememberFilmImages
import com.nextcloud.photos.images.rememberFolderImages
import com.nextcloud.photos.images.rememberLazyGridTiles
import com.nextcloud.photos.images.rememberMemoryCovers
import com.nextcloud.photos.images.rememberPersonCovers
import com.nextcloud.photos.images.rememberPlaceCovers
import com.nextcloud.photos.images.rememberPreviewBitmaps
import com.nextcloud.photos.images.rememberPublicAlbumImages
import com.nextcloud.photos.images.rememberTileImageLoader
import com.nextcloud.photos.images.rememberTrashPreviews
import com.nextcloud.photos.images.rememberViewerImage
import com.nextcloud.photos.navigation.AboutRoute
import com.nextcloud.photos.navigation.AccountsRoute
import com.nextcloud.photos.navigation.AddPhotosRoute
import com.nextcloud.photos.navigation.AllMemoriesRoute
import com.nextcloud.photos.navigation.BackupFolderRoute
import com.nextcloud.photos.navigation.BackupScreenRoute
import com.nextcloud.photos.navigation.BackupSettingsRoute
import com.nextcloud.photos.navigation.BackupSetupRoute
import com.nextcloud.photos.navigation.CollageRoute
import com.nextcloud.photos.navigation.CompareRoute
import com.nextcloud.photos.navigation.DeepLinkViewModel
import com.nextcloud.photos.navigation.DevicePhotoRoute
import com.nextcloud.photos.navigation.EditorRoute
import com.nextcloud.photos.navigation.FamilyLibraryRoute
import com.nextcloud.photos.navigation.FamilyReviewRoute
import com.nextcloud.photos.navigation.FreeUpRoute
import com.nextcloud.photos.navigation.FullScreenOverlaySceneStrategy
import com.nextcloud.photos.navigation.HomeRoute
import com.nextcloud.photos.navigation.LicensesRoute
import com.nextcloud.photos.navigation.LinkPrompt
import com.nextcloud.photos.navigation.LinkTarget
import com.nextcloud.photos.navigation.LoginRoute
import com.nextcloud.photos.navigation.MapPhotosRoute
import com.nextcloud.photos.navigation.MapRoute
import com.nextcloud.photos.navigation.MemoryRoute
import com.nextcloud.photos.navigation.NotBackedUpListRoute
import com.nextcloud.photos.navigation.NotificationsRoute
import com.nextcloud.photos.navigation.PaletteCommand
import com.nextcloud.photos.navigation.PartnerSharingRoute
import com.nextcloud.photos.navigation.PostcardRoute
import com.nextcloud.photos.navigation.PublicAlbumRoute
import com.nextcloud.photos.navigation.Route
import com.nextcloud.photos.navigation.ServerInfoRoute
import com.nextcloud.photos.navigation.SettingsRoute
import com.nextcloud.photos.navigation.ShareViaNextcloudRoute
import com.nextcloud.photos.navigation.SlideshowRoute
import com.nextcloud.photos.navigation.StickerPackRoute
import com.nextcloud.photos.navigation.StickerRoute
import com.nextcloud.photos.navigation.StorageRoute
import com.nextcloud.photos.navigation.ThroughTheYearsRoute
import com.nextcloud.photos.navigation.TimelineFoldersRoute
import com.nextcloud.photos.navigation.TvSetupRoute
import com.nextcloud.photos.navigation.UploadsRoute
import com.nextcloud.photos.navigation.ViewerRoute
import com.nextcloud.photos.navigation.YearInReviewRoute
import com.nextcloud.photos.navigation.coveredByOverlayDecorator
import com.nextcloud.photos.navigation.openDetail
import com.nextcloud.photos.navigation.openPalette
import com.nextcloud.photos.navigation.paletteIcon
import com.nextcloud.photos.navigation.paletteItems
import com.nextcloud.photos.navigation.paletteKeys
import com.nextcloud.photos.push.NotificationPermissionStep
import com.nextcloud.photos.wallpaper.WallpaperRotationViewModel
import kotlinx.coroutines.launch
import com.nextcloud.photos.feature.backup.BackupFolderRoute as BackupFolderScreenRoute
import com.nextcloud.photos.feature.backup.BackupOverviewRoute as BackupOverviewScreenRoute
import com.nextcloud.photos.feature.backup.BackupSettingsRoute as BackupSettingsScreenRoute
import com.nextcloud.photos.feature.backup.BackupSetupRoute as BackupSetupScreenRoute
import com.nextcloud.photos.feature.backup.FreeUpRoute as FreeUpScreenRoute
import com.nextcloud.photos.feature.backup.NotBackedUpRoute as NotBackedUpScreenRoute
import com.nextcloud.photos.feature.discover.family.FamilyReviewRoute as FamilyReviewScreenRoute
import com.nextcloud.photos.feature.discover.memories.MemoriesRoute as DiscoverMemoriesRoute
import com.nextcloud.photos.feature.discover.memories.YearInReviewRoute as YearInReviewScreenRoute
import com.nextcloud.photos.feature.editor.EditorRoute as EditorScreenRoute
import com.nextcloud.photos.feature.login.LoginRoute as LoginScreen
import com.nextcloud.photos.feature.login.tv.TvSetupRoute as TvSetupScreen
import com.nextcloud.photos.feature.settings.AboutRoute as AboutScreenRoute
import com.nextcloud.photos.feature.settings.AccountsRoute as AccountsScreenRoute
import com.nextcloud.photos.feature.settings.NotificationsRoute as NotificationsScreenRoute
import com.nextcloud.photos.feature.settings.PartnerSharingRoute as PartnerSharingScreenRoute
import com.nextcloud.photos.feature.settings.ServerInfoRoute as ServerInfoScreenRoute
import com.nextcloud.photos.feature.settings.SettingsRoute as SettingsScreenRoute
import com.nextcloud.photos.feature.settings.StorageRoute as StorageScreenRoute
import com.nextcloud.photos.feature.settings.TimelineFoldersRoute as TimelineFoldersScreenRoute
import com.nextcloud.photos.feature.upload.UploadsRoute as UploadsScreenRoute
import com.nextcloud.photos.feature.viewer.ViewerRoute as ViewerScreenRoute
import com.nextcloud.photos.feature.viewer.collage.CollageRoute as CollageScreenRoute
import com.nextcloud.photos.feature.viewer.compare.CompareRoute as CompareScreenRoute
import com.nextcloud.photos.feature.viewer.film.ThroughTheYearsRoute as ThroughTheYearsScreenRoute
import com.nextcloud.photos.feature.viewer.postcard.PostcardRoute as PostcardScreenRoute
import com.nextcloud.photos.feature.viewer.stickers.StickerPackRoute as StickerPackScreenRoute
import com.nextcloud.photos.feature.viewer.stickers.StickerRoute as StickerScreenRoute

/**
 * Root of the UI: sign-in while there is no account, otherwise the navigation graph (SPEC §4.1, §6.1).
 *
 * @param loginLink an nc://login link the app was opened with; [onLoginLinkConsumed] is called once it is shown
 */
@Composable
fun PhotosApp(
    loginLink: String?,
    onLoginLinkConsumed: () -> Unit,
    modifier: Modifier = Modifier,
    openBackup: Boolean = false,
    onOpenBackupConsumed: () -> Unit = {},
    deepLink: String? = null,
    onDeepLinkConsumed: () -> Unit = {},
    viewModel: AppViewModel = hiltViewModel(),
    assistantName: String? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val backupOffer by viewModel.backupOffer.collectAsStateWithLifecycle()
    val backupSummary by viewModel.backupSummary.collectAsStateWithLifecycle()
    val wipedAccount by viewModel.wipedAccount.collectAsStateWithLifecycle()
    wipedAccount?.let { label ->
        AlertDialog(
            onDismissRequest = viewModel::dismissWipeNotice,
            title = { Text(stringResource(R.string.remote_wipe_title)) },
            text = { Text(stringResource(R.string.remote_wipe_message, label)) },
            confirmButton = {
                TextButton(onClick = viewModel::dismissWipeNotice) { Text(stringResource(R.string.ok)) }
            },
        )
    }
    val certificate by viewModel.untrustedCertificate.collectAsStateWithLifecycle()
    certificate?.let { details ->
        CertificateDialog(details, onAnswer = viewModel::answerCertificate)
    }
    Surface(modifier = modifier.fillMaxSize()) {
        when (val current = state) {
            AppUiState.Loading -> Unit

            AppUiState.SignedOut -> {
                LaunchedEffect(loginLink) { if (loginLink != null) onLoginLinkConsumed() }
                LoginScreen(onSignedIn = {}, loginLink = loginLink)
                // A public album needs no account (SH-6): its link opens over the login.
                PublicAlbumWithoutAccount(deepLink, onDeepLinkConsumed)
            }

            is AppUiState.SignedIn -> {
                val notificationPrompt by viewModel.notificationPrompt.collectAsStateWithLifecycle()
                NotificationPermissionStep(notificationPrompt, onDone = viewModel::notificationPromptDone)
                SignedInApp(
                    state = current,
                    backupOffer = backupOffer,
                    loginLink = loginLink,
                    onLoginLinkConsumed = onLoginLinkConsumed,
                    onSwitchAccount = viewModel::switchTo,
                    onRemoveAccount = viewModel::remove,
                    backup = BackupEntry(backupSummary, openBackup, onOpenBackupConsumed),
                    link = LinkEntry(deepLink, onDeepLinkConsumed, assistantName),
                    castSupported = viewModel.castSupported.collectAsStateWithLifecycle().value,
                )
            }
        }
    }
}

/** "Share via Nextcloud" for a folder (FS-1, FS-2), which is not in the index: its name comes along (SH-7). */
private fun shareFolder(features: ServerFeatures?, open: (Route) -> Unit): ((Long, String) -> Unit)? =
    if (features?.sharingApi == true) {
        { fileId, name -> open(ShareViaNextcloudRoute(fileId, name)) }
    } else {
        null
    }

@Suppress("CyclomaticComplexMethod") // the app's navigation graph: one entry per screen
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun SignedInApp(
    state: AppUiState.SignedIn,
    backupOffer: Boolean,
    loginLink: String?,
    onLoginLinkConsumed: () -> Unit,
    onSwitchAccount: (AccountId) -> Unit,
    onRemoveAccount: (AccountId) -> Unit,
    backup: BackupEntry = BackupEntry(),
    link: LinkEntry = LinkEntry(),
    castSupported: Boolean = false,
) {
    // Guest Mode (SPEC §8): only the album's or memory's photos until it is ended; links open nothing meanwhile.
    val guest: GuestModeHostViewModel = hiltViewModel()
    val guestState by guest.state.collectAsStateWithLifecycle()
    if (!guestState.checked) return
    if (guestState.show != null) {
        val loader = SingletonImageLoader.get(LocalPlatformContext.current)
        GuestModeScreen(
            state = guestState,
            covers = rememberPlaceCovers(state.current, loader),
            image = rememberViewerImage(state.current, loader, emptyMap()),
            onEnd = guest::end,
        )
        return
    }
    val backStack = rememberNavBackStack(HomeRoute)
    // The command palette (Ctrl+K, and the Search tab's button), SPEC §7.7.
    var paletteOpen by rememberSaveable { mutableStateOf(false) }
    // The tab and the collection a link chooses (SPEC §4.6).
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.LIBRARY) }
    var collectionRequest by remember { mutableStateOf<OpenCollection?>(null) }
    DeepLinks(link) { target ->
        backStack.openLink(target, onTab = { selectedTab = it }, onCollection = { collectionRequest = it })
    }
    val imageLoader = SingletonImageLoader.get(LocalPlatformContext.current)
    // Edited photos show their edit everywhere (SPEC §7.16).
    val edited by hiltViewModel<PhotoEditsViewModel>().recipes.collectAsStateWithLifecycle()
    val tileImages = rememberTileImageLoader(state.current, imageLoader, edited)
    val viewerImage = rememberViewerImage(state.current, imageLoader, edited)
    val editorImages = rememberEditorImages(state.current, imageLoader)
    val albumCovers = rememberAlbumCovers(state.current, imageLoader)
    val folderImages = rememberFolderImages(state.current, imageLoader)
    val trashPreviews = rememberTrashPreviews(state.current, imageLoader)
    val memoryCovers = rememberMemoryCovers(state.current, imageLoader)
    val placeCovers = rememberPlaceCovers(state.current, imageLoader)
    val personCovers = rememberPersonCovers(state.current, imageLoader)
    val filmImages = rememberFilmImages(state.current, imageLoader)
    // "Add to album" for a selection or the viewer's photo (AL-4); the sheet shows over everything.
    var addToAlbum by remember { mutableStateOf<List<Long>?>(null) }
    val onAddToAlbum: ((List<Long>) -> Unit)? = if (state.features?.photosDav == true) ({ addToAlbum = it }) else null
    // "Tags…" for a selection or the viewer's photo (SPEC §7.10) where the server has system tags.
    var editTags by remember { mutableStateOf<List<Long>?>(null) }
    val onEditTags = tagsAction(state.features) { editTags = it }
    // "Adjust date and time…" and "Set location…" for a selection or the viewer's photo (SPEC §7.16).
    var editMetadata by remember { mutableStateOf<MetadataEditRequest?>(null) }
    val metadataLauncher =
        remember { MetadataEditLauncher { ids, mode -> editMetadata = MetadataEditRequest(ids, mode) } }
    // "Compare" for 2–4 photos (SPEC §7.8), over the grid.
    val compareLauncher = remember(backStack) { CompareLauncher { ids -> backStack.add(CompareRoute(ids)) } }
    // "Send as postcard…" (SPEC §8) from the viewer.
    val postcardLauncher = remember(backStack) { PostcardLauncher { id -> backStack.add(PostcardRoute(id)) } }
    // "Make sticker" (SPEC §8) from the viewer.
    val stickerLauncher = remember(backStack) { StickerLauncher { id -> backStack.add(StickerRoute(id)) } }
    // "Make sticker pack" (SPEC §8) from a person's menu.
    val stickerPackLauncher = remember(backStack) {
        StickerPackLauncher { person -> backStack.add(StickerPackRoute(person)) }
    }
    // "Through the years" (SPEC §8) from a person's menu and Memories.
    val throughTheYearsLauncher = remember(backStack) {
        ThroughTheYearsLauncher { person -> backStack.add(ThroughTheYearsRoute(person)) }
    }
    // Collages and cards (SPEC §8), over the screen they were made from.
    val collageLauncher = remember(backStack) {
        CollageLauncher { source ->
            backStack.add(
                when (source) {
                    is CollageSource.Selection -> CollageRoute(fileIds = source.fileIds)
                    is CollageSource.Album -> CollageRoute(albumId = source.albumId)
                    is CollageSource.Memory -> CollageRoute(memoryId = source.memoryId)
                },
            )
        }
    }
    // "Share via Nextcloud" (SH-7) only where the server has the Sharing app's API (Nextcloud 36+).
    val onShareViaNextcloud: ((Long) -> Unit)? = if (state.features?.sharingApi == true) {
        { fileId -> backStack.add(ShareViaNextcloudRoute(fileId)) }
    } else {
        null
    }
    // The same for a folder (FS-1, FS-2), which is not in the index: its name comes along.
    val onShareFolder = shareFolder(state.features) { backStack.add(it) }
    // "Share as link" (SH-4): an album with a public link, where albums can be shared.
    var quickShare by remember { mutableStateOf<QuickShareRequest?>(null) }
    val onShareLink = quickShareAction(state.features) { quickShare = QuickShareRequest(it) }
    // Memories (SPEC §7.12): a memory's screen, its slideshow and its menu (ME-4).
    val memoryActions = memoryActions(
        open = { backStack.add(it) },
        albums = state.features?.photosDav == true,
        onShareLink = onShareLink,
        onShareMemory = { ids, title -> quickShare = QuickShareRequest(ids, title) },
        onAddToAlbum = onAddToAlbum,
        onShareViaNextcloud = onShareViaNextcloud,
        tv = castSupported,
    )
    val messages = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Photos and videos dropped from other apps and windows are uploaded (SPEC §6.6, §7.24); onto an album, they go
    // into it, and this app's own photos are added to it.
    val uploads: UploadViewModel = hiltViewModel()
    val albums: AlbumsViewModel = hiltViewModel()
    val albumAdding = remember(uploads, albums, backStack) {
        AlbumAdding(uploads, albums::add, onPickPhotos = { backStack.add(AddPhotosRoute(it)) })
    }
    UploadEvents(uploads)
    LaunchedEffect(loginLink) {
        if (loginLink != null) {
            backStack.add(LoginRoute(loginLink))
            onLoginLinkConsumed()
        }
    }
    // The backup step after the first login (SPEC §7.18.1); it stores that it was shown when it closes.
    LaunchedEffect(backupOffer) {
        if (backupOffer && backStack.none { it is BackupSetupRoute }) backStack.add(BackupSetupRoute)
    }
    // The backup screen from a backup notification or the Quick Settings tiles' long press (SPEC §7.18.6).
    LaunchedEffect(backup.open) { backStack.openBackupScreen(backup) }
    val openPhoto: (Long, Long?, String?) -> Unit = { fileId, album, folder ->
        ViewerOpenTrace.begin(fileId)
        backStack.add(photoRoute(fileId, album, folder))
    }
    // Places (SPEC §7.8): the map, place covers, and the viewer paging through a place's or a map area's photos.
    val previewBitmaps = rememberPreviewBitmaps(state.current, imageLoader)
    val places = remember(placeCovers, backStack, previewBitmaps) {
        PlacesSlots(MapLibrePhotoMap, placeCovers, bitmaps = previewBitmaps, onOpenPhoto = { fileId, selection ->
            backStack.add(ViewerRoute(fileId, map = selection.encode()))
        })
    }
    // "Show in folder" (FS-3): the viewer closes and Collections opens the photo's folder with the photo marked; the
    // folders need the Photos app (FS-1).
    val onShowInFolder: ((FolderLocation, Long) -> Unit)? = if (state.features?.photosDav == true) {
        { location, fileId ->
            backStack.backToHome()
            selectedTab = MainTab.COLLECTIONS
            collectionRequest = OpenCollection.Folder(location.view, location.path, highlight = fileId)
        }
    } else {
        null
    }
    // "Then and now" of a photo (iOS §15.6): the viewer closes and Collections opens the spot around it.
    val onThenAndNow: (Long) -> Unit = { fileId ->
        backStack.backToHome()
        selectedTab = MainTab.COLLECTIONS
        collectionRequest = OpenCollection.ThenAndNow(ThenAndNow.aroundId(fileId))
    }
    // The info pane's map (SPEC §7.4); a tap opens the map there (MP-2).
    val locationMap = remember(backStack) { locationMap { lat, lon -> backStack.add(MapRoute(lat, lon)) } }
    // The viewer is drawn over the screen it was opened from (SPEC §6.2); settings are list-detail (§6.1).
    val overlayShown = remember {
        derivedStateOf { isOverlay(backStack.lastOrNull()) }
    }
    // "Share via Nextcloud" over the viewer: the viewer stays composed under it but gets no keys and no TalkBack.
    val viewerCovered = remember {
        derivedStateOf { backStack.lastOrNull().let { it is ShareViaNextcloudRoute || it is EditorRoute } }
    }
    val listDetail = rememberListDetailSceneStrategy<NavKey>(
        // Back closes the detail next to the list, as on a phone.
        backNavigationBehavior = BackNavigationBehavior.PopLatest,
    )
    val openSettingsDetail: (Route) -> Unit = { route -> backStack.openDetail(route) { it is SettingsRoute } }
    val tabStates = rememberSaveableStateHolder()
    // Benchmark builds only: the Compose grid instead of the RecyclerView (SPEC §13).
    val lazyGridTiles = if (LocalComposeGrid.current) rememberLazyGridTiles(state.current, imageLoader) else null
    // The grid or viewer on top tells the command palette its selection (SPEC §7.7).
    val paletteSelections = remember { PaletteSelections() }
    CompositionLocalProvider(
        LocalPaletteSelections provides paletteSelections,
        LocalTileLocators provides remember { TileLocators() },
        LocalLazyGridTiles provides lazyGridTiles,
        LocalMetadataEditLauncher provides metadataLauncher,
        LocalCompareLauncher provides compareLauncher,
        LocalPostcardLauncher provides postcardLauncher,
        LocalStickerLauncher provides stickerLauncher,
        LocalStickerPackLauncher provides stickerPackLauncher,
        LocalThroughTheYearsLauncher provides throughTheYearsLauncher,
        // The info pane's faces, cut as the People view's covers (as iOS).
        LocalFaceImage provides remember(personCovers) {
            FaceImage { item, box, modifier ->
                FaceCover(PersonCover(item.fileId, item.etag, box, item.width, item.height), personCovers, modifier)
            }
        },
        LocalCollageLauncher provides collageLauncher,
        LocalWallpaperRotation provides hiltViewModel<WallpaperRotationViewModel>(),
    ) {
        UploadDropTarget(Modifier.fillMaxSize(), viewModel = uploads) {
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeLastOrNull() },
                sceneStrategies = listOf(FullScreenOverlaySceneStrategy(), listDetail),
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                    coveredByOverlayDecorator(overlayShown),
                ),
                entryProvider = entryProvider {
                    entry<HomeRoute> {
                        HomeScreen(
                            current = state.current,
                            accounts = state.accounts,
                            needsLogin = state.needsLogin,
                            onSwitchAccount = onSwitchAccount,
                            onAddAccount = { backStack.add(LoginRoute()) },
                            onRemoveAccount = onRemoveAccount,
                            onOpenSettings = { backStack.add(SettingsRoute) },
                            onManageAccounts = { backStack.add(AccountsRoute) },
                            backupSummary = backup.summary,
                            onOpenBackup = { backStack.add(BackupScreenRoute) },
                            uploadActions = { UploadActions(onOpenUploads = { backStack.add(UploadsRoute) }) },
                        ) { actions ->
                            MainTabs(selected = selectedTab, onSelect = { selectedTab = it }) { tab ->
                                // Each tab keeps its state (scroll position, open collection) while another one
                                // shows, per account: after switching, nothing of the other account's screens is
                                // reused (grids, scroll positions keyed by file ids, which repeat across servers).
                                key(state.current.id) {
                                    tabStates.SaveableStateProvider("${state.current.id.value}/${tab.name}") {
                                        when (tab) {
                                            MainTab.LIBRARY -> LibraryRoute(
                                                images = tileImages,
                                                onOpenPhoto = { openPhoto(it, null, null) },
                                                actions = actions,
                                                onLogIn = { backStack.add(LoginRoute()) },
                                                onAddToAlbum = onAddToAlbum,
                                                onShareViaNextcloud = onShareViaNextcloud,
                                                onShareLink = onShareLink,
                                                timelineHeader = {
                                                    MemoriesStripRoute(
                                                        covers = memoryCovers,
                                                        onOpen = { backStack.add(MemoryRoute(it.id)) },
                                                        onPlay = memoryActions.onPlay,
                                                        onAll = { backStack.add(AllMemoriesRoute) },
                                                        onOpenYear = { backStack.add(YearInReviewRoute(it)) },
                                                    )
                                                },
                                                onEditTags = onEditTags,
                                            )

                                            MainTab.COLLECTIONS -> CollectionsPane(
                                                request = collectionRequest,
                                                onRequestHandled = { collectionRequest = null },
                                                list = { selected, onOpen ->
                                                    CollectionsList(
                                                        onOpen = onOpen,
                                                        online = state.online,
                                                        actions = actions,
                                                        selected = selected,
                                                        covers = albumCovers,
                                                        adding = albumAdding.takeIf { onAddToAlbum != null },
                                                        // Folders and "Shared with you" need the Photos app (FS-1).
                                                        folders = state.features?.photosDav == true,
                                                        trashbin = state.features?.trashbin == true,
                                                        tags = state.features?.systemTags == true,
                                                        // People (PE-2) where the server has Recognize.
                                                        people = state.features?.recognize == true,
                                                        onOpenPublicAlbum = { link ->
                                                            backStack.add(PublicAlbumRoute(link.serverUrl, link.token))
                                                        },
                                                    )
                                                },
                                                detail = { open, onBack, onOpen ->
                                                    CollectionDetail(
                                                        open = open,
                                                        images = tileImages,
                                                        onOpenPhoto = { id, album, folder ->
                                                            openPhoto(id, album, folder)
                                                        },
                                                        onBack = onBack,
                                                        onLogIn = { backStack.add(LoginRoute()) },
                                                        onAddToAlbum = onAddToAlbum,
                                                        adding = albumAdding.takeIf { onAddToAlbum != null },
                                                        covers = albumCovers,
                                                        onShareViaNextcloud = onShareViaNextcloud,
                                                        onOpen = onOpen,
                                                        folderImages = folderImages,
                                                        onShareFolder = onShareFolder,
                                                        onShareLink = onShareLink,
                                                        onOpenArchived = {
                                                            backStack.add(ViewerRoute(it, archive = true))
                                                        },
                                                        trashPreviews = trashPreviews,
                                                        memoryCovers = memoryCovers,
                                                        memoryActions = memoryActions,
                                                        onEditTags = onEditTags,
                                                        onOpenTagged = { id, tag ->
                                                            backStack.add(ViewerRoute(id, tag = tag))
                                                        },
                                                        places = places,
                                                        personCovers = personCovers,
                                                        onOpenPersonPhoto = { id, person ->
                                                            backStack.add(ViewerRoute(id, person = person))
                                                        },
                                                        onOpenSmartAlbumPhoto = { id, smart ->
                                                            backStack.add(ViewerRoute(id, smartAlbum = smart))
                                                        },
                                                        onOpenInsightsPhoto = { id, filter ->
                                                            backStack.add(ViewerRoute(id, insights = filter))
                                                        },
                                                        // Free-up where it can run, else Backup (as iOS §19.3).
                                                        onOpenFreeUp = { ready ->
                                                            backStack.add(if (ready) FreeUpRoute else BackupScreenRoute)
                                                        },
                                                    )
                                                },
                                            )

                                            MainTab.SEARCH -> SearchRoute(
                                                images = tileImages,
                                                onOpenPhoto = { id, search ->
                                                    backStack.add(ViewerRoute(id, search = search))
                                                },
                                                onOpenPalette = { paletteOpen = true },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    entry<AddPhotosRoute> { route ->
                        AlbumPickerRoute(
                            albumId = route.albumId,
                            images = tileImages,
                            onPicked = { albums.add(route.albumId, it) },
                            onClose = { backStack.removeLastOrNull() },
                            onLogIn = { backStack.add(LoginRoute()) },
                        )
                    }
                    entry<UploadsRoute> {
                        UploadsScreenRoute(onBack = { backStack.removeLastOrNull() })
                    }
                    entry<ViewerRoute>(metadata = FullScreenOverlaySceneStrategy.overlay()) { route ->
                        val covered = viewerCovered.value
                        CompositionLocalProvider(LocalCovered provides covered) {
                            // The same Box either way, so that the viewer's state survives the share screen.
                            Box(if (covered) Modifier.clearAndSetSemantics {} else Modifier) {
                                ViewerScreenRoute(
                                    fileId = route.fileId,
                                    image = viewerImage,
                                    onClose = { backStack.removeLastOrNull() },
                                    albumId = route.albumId,
                                    folder = route.folder,
                                    onAddToAlbum = onAddToAlbum,
                                    onShareViaNextcloud = onShareViaNextcloud,
                                    onShareLink = onShareLink,
                                    archive = route.archive,
                                    memory = route.memory,
                                    tag = route.tag,
                                    onEditTags = onEditTags,
                                    map = route.map,
                                    locationMap = locationMap,
                                    person = route.person,
                                    onShowInFolder = onShowInFolder,
                                    search = route.search,
                                    smartAlbum = route.smartAlbum,
                                    insights = route.insights,
                                    onEdit = { backStack.add(EditorRoute(it)) },
                                    onThenAndNow = onThenAndNow,
                                )
                                // An archived photo is not shown again after the app was in the background (§7.13).
                                if (route.archive) {
                                    HiddenInRecents()
                                    CloseInBackground { backStack.remove(route) }
                                }
                            }
                        }
                    }
                    // The map at a photo's location, from the info pane (MP-2); its markers open on top.
                    entry<MapRoute> { route ->
                        PhotoMapRoute(
                            surface = MapLibrePhotoMap,
                            covers = placeCovers,
                            actions = MapActions(
                                onOpenPhoto = { fileId, area ->
                                    places.onOpenPhoto(fileId, MapSelection.OfArea(area))
                                },
                                onOpenArea = { backStack.add(MapPhotosRoute(MapSelection.OfArea(it).encode())) },
                            ),
                            onBack = { backStack.removeLastOrNull() },
                            latitude = route.latitude,
                            longitude = route.longitude,
                        )
                    }
                    entry<MapPhotosRoute> { route ->
                        MapSelection.decode(route.selection)?.let { selection ->
                            MapPhotosDetail(
                                selection = selection,
                                images = tileImages,
                                onOpenPhoto = { places.onOpenPhoto(it, selection) },
                                onBack = { backStack.removeLastOrNull() },
                                onLogIn = { backStack.add(LoginRoute()) },
                                onAddToAlbum = onAddToAlbum,
                                onShareViaNextcloud = onShareViaNextcloud,
                                onShareLink = onShareLink,
                            )
                        }
                    }
                    entry<AllMemoriesRoute> {
                        DiscoverMemoriesRoute(
                            covers = memoryCovers,
                            onOpen = { backStack.add(MemoryRoute(it.id)) },
                            onPlay = memoryActions.onPlay,
                            onBack = { backStack.removeLastOrNull() },
                            onOpenYear = memoryActions.onOpenYear,
                            prompts = PromptSlots(placeCovers) { albumId ->
                                backStack.backToHome()
                                selectedTab = MainTab.COLLECTIONS
                                collectionRequest = OpenCollection.Album(albumId)
                            },
                            family = FamilySlots(placeCovers) { backStack.add(FamilyReviewRoute) },
                        )
                    }
                    entry<YearInReviewRoute> { route ->
                        YearInReviewScreenRoute(
                            year = route.year,
                            photos = placeCovers,
                            onBack = { backStack.removeLastOrNull() },
                            onPlayFilm = { backStack.add(SlideshowRoute(it)) },
                            faces = personCovers,
                        )
                    }
                    entry<MemoryRoute> { route ->
                        MemoryDetail(
                            memoryId = route.id,
                            images = tileImages,
                            covers = memoryCovers,
                            actions = memoryActions,
                            onBack = { backStack.removeLastOrNull() },
                            onLogIn = { backStack.add(LoginRoute()) },
                        )
                    }
                    entry<SlideshowRoute>(metadata = FullScreenOverlaySceneStrategy.overlay()) { route ->
                        if (route.tv) {
                            // "Show on TV" keeps the slideshow, whose slides follow on the TV (SPEC §7.12).
                            MemorySlideshowRoute(
                                memoryId = route.memoryId,
                                showOnTv = true,
                                image = viewerImage,
                                onClose = { backStack.removeLastOrNull() },
                            )
                        } else {
                            // Every memory plays as a film (SPEC §8, as iOS §15.1).
                            MemoryFilmRoute(
                                memoryId = route.memoryId,
                                pictures = filmImages,
                                onClose = { backStack.removeLastOrNull() },
                                exportOnOpen = route.export,
                            )
                        }
                    }
                    entry<DevicePhotoRoute>(metadata = FullScreenOverlaySceneStrategy.overlay()) { route ->
                        DevicePhotoRoute(mediaStoreId = route.mediaStoreId, onClose = { backStack.removeLastOrNull() })
                    }
                    entry<CompareRoute>(metadata = FullScreenOverlaySceneStrategy.overlay()) { route ->
                        CompareScreenRoute(
                            fileIds = route.fileIds,
                            image = viewerImage,
                            onClose = { backStack.removeLastOrNull() },
                        )
                    }
                    entry<CollageRoute>(metadata = FullScreenOverlaySceneStrategy.overlay()) { route ->
                        CollageScreenRoute(
                            source = when {
                                route.albumId != null -> CollageSource.Album(route.albumId)
                                route.memoryId != null -> CollageSource.Memory(route.memoryId)
                                else -> CollageSource.Selection(route.fileIds)
                            },
                            pictures = filmImages,
                            onClose = { backStack.removeLastOrNull() },
                        )
                    }
                    entry<StickerPackRoute>(metadata = FullScreenOverlaySceneStrategy.overlay()) { route ->
                        StickerPackScreenRoute(
                            person = route.person,
                            pictures = filmImages,
                            onClose = { backStack.removeLastOrNull() },
                        )
                    }
                    entry<ThroughTheYearsRoute>(metadata = FullScreenOverlaySceneStrategy.overlay()) { route ->
                        ThroughTheYearsScreenRoute(
                            person = route.person,
                            pictures = filmImages,
                            onClose = { backStack.removeLastOrNull() },
                        )
                    }
                    entry<StickerRoute>(metadata = FullScreenOverlaySceneStrategy.overlay()) { route ->
                        StickerScreenRoute(
                            fileId = route.fileId,
                            pictures = filmImages,
                            onClose = { backStack.removeLastOrNull() },
                        )
                    }
                    entry<PostcardRoute>(metadata = FullScreenOverlaySceneStrategy.overlay()) { route ->
                        PostcardScreenRoute(
                            fileId = route.fileId,
                            pictures = filmImages,
                            onClose = { backStack.removeLastOrNull() },
                        )
                    }
                    entry<EditorRoute>(metadata = FullScreenOverlaySceneStrategy.overlay()) { route ->
                        EditorScreenRoute(
                            fileId = route.fileId,
                            images = editorImages,
                            onClose = { backStack.removeLastOrNull() },
                        )
                    }
                    entry<PublicAlbumRoute>(metadata = FullScreenOverlaySceneStrategy.overlay()) { route ->
                        PublicAlbumScreenRoute(
                            serverUrl = route.serverUrl,
                            token = route.token,
                            images = rememberPublicAlbumImages(route.serverUrl, route.token, imageLoader),
                            onClose = { backStack.removeLastOrNull() },
                        )
                    }
                    entry<ShareViaNextcloudRoute>(metadata = FullScreenOverlaySceneStrategy.overlay()) { route ->
                        NextcloudShareRoute(
                            fileId = route.fileId,
                            name = route.name,
                            onClose = { backStack.removeLastOrNull() },
                        )
                    }
                    entry<SettingsRoute>(
                        metadata = ListDetailSceneStrategy.listPane(detailPlaceholder = { SettingsPlaceholder() }),
                    ) {
                        SettingsScreenRoute(
                            onBack = { backStack.removeLastOrNull() },
                            onOpenAccounts = { openSettingsDetail(AccountsRoute) },
                            onOpenServerInfo = { openSettingsDetail(ServerInfoRoute) },
                            onOpenAbout = { openSettingsDetail(AboutRoute) },
                            onOpenTimelineFolders = { openSettingsDetail(TimelineFoldersRoute) },
                            onOpenStorage = { openSettingsDetail(StorageRoute) },
                            onOpenBackup = { openSettingsDetail(BackupSettingsRoute) },
                            onOpenNotifications = { openSettingsDetail(NotificationsRoute) },
                            onSetUpTv = { backStack.add(TvSetupRoute) },
                            onOpenFamily = { openSettingsDetail(FamilyLibraryRoute) },
                            onOpenPartnerSharing = { openSettingsDetail(PartnerSharingRoute) },
                        )
                    }
                    entry<TvSetupRoute>(metadata = FullScreenOverlaySceneStrategy.overlay()) {
                        TvSetupScreen(onClose = { backStack.removeLastOrNull() })
                    }
                    entry<BackupSetupRoute> {
                        BackupSetupScreenRoute(onFinished = { backStack.remove(BackupSetupRoute) })
                    }
                    entry<BackupSettingsRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
                        BackupSettingsScreenRoute(
                            onBack = { backStack.removeLastOrNull() },
                            onOpenFolder = { backStack.add(BackupFolderRoute(it)) },
                            onOpenOverview = { backStack.toggleBackup(BackupScreenRoute, from = BackupSettingsRoute) },
                        )
                    }
                    entry<BackupScreenRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
                        BackupOverviewScreenRoute(
                            onBack = { backStack.removeLastOrNull() },
                            onOpenNotBackedUp = { backStack.add(NotBackedUpListRoute) },
                            onOpenSettings = { backStack.toggleBackup(BackupSettingsRoute, from = BackupScreenRoute) },
                            onOpenFolder = { backStack.add(BackupFolderRoute(it)) },
                            onOpenFreeUp = { backStack.add(FreeUpRoute) },
                        )
                    }
                    entry<FreeUpRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
                        FreeUpScreenRoute(
                            thumbnail = remember(imageLoader) { deviceThumbnail(imageLoader) },
                            onBack = { backStack.removeLastOrNull() },
                        )
                    }
                    entry<NotBackedUpListRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
                        NotBackedUpScreenRoute(
                            thumbnail = remember(imageLoader) { deviceThumbnail(imageLoader) },
                            onBack = { backStack.removeLastOrNull() },
                            onOpen = { backStack.add(DevicePhotoRoute(it)) },
                        )
                    }
                    entry<BackupFolderRoute>(metadata = ListDetailSceneStrategy.detailPane()) { route ->
                        BackupFolderScreenRoute(folderKey = route.folderKey, onBack = { backStack.removeLastOrNull() })
                    }
                    entry<StorageRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
                        StorageScreenRoute(
                            onBack = { backStack.removeLastOrNull() },
                            // Only while backup runs for this account: what it frees is what backup put on the server.
                            onOpenFreeUp = if (backup.summary != null) ({ backStack.add(FreeUpRoute) }) else null,
                        )
                    }
                    entry<FamilyReviewRoute> {
                        FamilyReviewScreenRoute(
                            thumbnails = placeCovers,
                            onBack = { backStack.removeLastOrNull() },
                            onOptions = { backStack.add(FamilyLibraryRoute) },
                        )
                    }
                    entry<FamilyLibraryRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
                        FamilySetupRoute(covers = personCovers, onBack = { backStack.removeLastOrNull() })
                    }
                    entry<NotificationsRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
                        NotificationsScreenRoute(onBack = { backStack.removeLastOrNull() })
                    }
                    entry<PartnerSharingRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
                        PartnerSharingScreenRoute(
                            onBack = { backStack.removeLastOrNull() },
                            onShareFolder = onShareFolder,
                        )
                    }
                    entry<TimelineFoldersRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
                        TimelineFoldersScreenRoute(onBack = { backStack.removeLastOrNull() })
                    }
                    entry<AccountsRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
                        AccountsScreenRoute(onBack = {
                            backStack.removeLastOrNull()
                        }, onAddAccount = { backStack.add(LoginRoute()) })
                    }
                    entry<ServerInfoRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
                        ServerInfoScreenRoute(onBack = { backStack.removeLastOrNull() })
                    }
                    entry<AboutRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
                        AboutScreenRoute(onBack = {
                            backStack.removeLastOrNull()
                        }, onOpenLicenses = { backStack.add(LicensesRoute) })
                    }
                    entry<LicensesRoute>(metadata = ListDetailSceneStrategy.detailPane()) {
                        LicensesScreen(
                            librariesResource = R.raw.aboutlibraries,
                            onBack = { backStack.removeLastOrNull() },
                        )
                    }
                    entry<LoginRoute> { route ->
                        LoginScreen(
                            onSignedIn = { backStack.removeLastOrNull() },
                            loginLink = route.loginLink,
                        )
                    }
                },
            )
        }
        // "From this device" in an album (AL-4) opens the upload sheet with the album chosen.
        UploadSheetHost(uploads)
        CommandPaletteHost(
            open = paletteOpen,
            onOpen = { paletteOpen = it },
            items = { resources -> paletteItems(state.features, backup.summary != null, resources) },
            uploads = uploads,
            albums = albums,
            selections = paletteSelections,
        ) { action ->
            backStack.openPalette(action, onTab = { selectedTab = it }, onCollection = { collectionRequest = it })
        }
        addToAlbum?.let { ids ->
            AddToAlbumSheet(fileIds = ids, covers = albumCovers, onDismiss = { addToAlbum = null })
        }
        QuickShareHost(quickShare, onDismiss = { quickShare = null })
        TagPickerHost(editTags, onDismiss = { editTags = null })
        editMetadata?.let { request ->
            MetadataEditSheet(fileIds = request.fileIds, mode = request.mode, onDismiss = { editMetadata = null })
        }
        AlbumMessages(onMessage = { text -> scope.launch { messages.showSnackbar(text) } })
        Box(Modifier.fillMaxSize().navigationBarsPadding(), contentAlignment = Alignment.BottomCenter) {
            SnackbarHost(messages, Modifier.padding(bottom = MESSAGE_BOTTOM))
        }
    }
}

/**
 * The command palette over the app (SPEC §7.7): Ctrl+K opens it wherever the keyboard is; its commands Upload photos
 * (the photo picker, then the upload sheet) and New album (then the album opens) run here, commands on the selection
 * go to the grid or viewer that was on top when it opened ([selections]), everything else goes through [onGo].
 */
@Suppress("LongParameterList", "CyclomaticComplexMethod") // one branch per kind of command
@Composable
private fun CommandPaletteHost(
    open: Boolean,
    onOpen: (Boolean) -> Unit,
    items: (Resources) -> List<CommandPalette.Item>,
    uploads: UploadViewModel,
    albums: AlbumsViewModel,
    selections: PaletteSelections,
    onGo: (CommandPalette.Action) -> Unit,
) {
    val title = stringResource(R.string.palette_shortcuts)
    val shortcut = stringResource(R.string.palette_shortcut_open)
    val group = remember(title, shortcut) {
        paletteKeys.group(title) { shortcut }
    }
    KeyShortcuts(group) { press ->
        (paletteKeys.command(press) != null).also { if (it) onOpen(true) }
    }
    val resolver = LocalContext.current.contentResolver
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        uploads.open(uris.map(Uri::toString), uris.map { resolver.getType(it) }, copy = false)
    }
    var newAlbum by rememberSaveable { mutableStateOf(false) }
    // The selection of the grid or viewer on top when the palette opens (as iOS, which keeps the focused grid's).
    val selection = remember(open) { if (open) selections.current() else null }
    val ownAlbums by albums.state.collectAsStateWithLifecycle()
    if (open) {
        val resources = LocalResources.current
        val fixed = remember(resources, items) { items(resources) }
        val canAdd = selection?.commands?.containsKey(CommandPalette.SelectionCommand.ADD_TO_ALBUM) == true
        val selectionState = remember(selection, ownAlbums.albums, canAdd) {
            PaletteSelectionState(
                count = selection?.count ?: 0,
                commands = selection?.commands?.keys.orEmpty(),
                albums = if (canAdd) ownAlbums.albums.map { it.id to it.name } else emptyList(),
                canRate = selection?.rate != null,
            )
        }
        CommandPaletteDialog(
            fixed = fixed,
            selection = selectionState,
            icons = ::paletteIcon,
            onDismiss = { onOpen(false) },
            onAction = { action ->
                if (action is CommandPalette.Action.OnSelection) {
                    selection?.commands?.get(action.command)?.invoke()
                    return@CommandPaletteDialog
                }
                if (action is CommandPalette.Action.Rate) {
                    selection?.rate?.invoke(action.stars)
                    return@CommandPaletteDialog
                }
                if (action is CommandPalette.Action.AddToAlbum) {
                    selection?.let {
                        albums.add(action.id, it.fileIds())
                        it.onDone()
                    }
                    return@CommandPaletteDialog
                }
                when ((action as? CommandPalette.Action.Command)?.command) {
                    PaletteCommand.UPLOAD.id -> pickMedia.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                    )

                    PaletteCommand.NEW_ALBUM.id -> newAlbum = true

                    // Sync now ran in the palette.
                    PaletteCommand.SYNC_NOW.id -> Unit

                    else -> onGo(action)
                }
            },
        )
    }
    if (newAlbum) {
        AlbumDialogHost(
            dialog = AlbumDialog.Create,
            onDismiss = { newAlbum = false },
            onCreated = { onGo(CommandPalette.Action.OpenAlbum(it)) },
            viewModel = albums,
        )
    }
}

/**
 * The backup in the account menu (SPEC §7.18.7) and the request to open the backup screen from a notification or the
 * Quick Settings tiles (§7.18.6).
 */
data class BackupEntry(
    val summary: BackupSummary? = null,
    val open: Boolean = false,
    val onOpenConsumed: () -> Unit = {},
)

/**
 * An nc-photos:// link the app was opened with (SPEC §4.6), or something the assistant asked to open by its [name]
 * (SPEC §7.23); [onConsumed] once it was taken.
 */
data class LinkEntry(val url: String? = null, val onConsumed: () -> Unit = {}, val name: String? = null)

/**
 * Opens [link] (SPEC §4.6) with [open] once it is resolved: at once in the account shown, after "Switch" for another
 * logged-in account, or explains a link of an account that is not logged in here.
 */
@Composable
private fun DeepLinks(link: LinkEntry, open: (LinkTarget) -> Unit) {
    val links: DeepLinkViewModel = hiltViewModel()
    LaunchedEffect(link.url, link.name) {
        if (link.url != null || link.name != null) {
            link.url?.let(links::open)
            link.name?.let(links::openNamed)
            link.onConsumed()
        }
    }
    val target by links.target.collectAsStateWithLifecycle()
    LaunchedEffect(target) {
        target?.let {
            open(it)
            links.consumed()
        }
    }
    val prompt by links.prompt.collectAsStateWithLifecycle()
    when (val current = prompt) {
        is LinkPrompt.SwitchAccount -> AlertDialog(
            onDismissRequest = links::dismissPrompt,
            title = { Text(stringResource(R.string.link_switch_account_title)) },
            text = { Text(stringResource(R.string.link_switch_account_message, current.account.label)) },
            confirmButton = {
                TextButton(onClick = links::confirmSwitch) { Text(stringResource(R.string.link_switch_account)) }
            },
            dismissButton = {
                TextButton(onClick = links::dismissPrompt) { Text(stringResource(R.string.link_cancel)) }
            },
        )

        is LinkPrompt.UnknownAccount -> AlertDialog(
            onDismissRequest = links::dismissPrompt,
            title = { Text(stringResource(R.string.link_unknown_account_title)) },
            text = { Text(stringResource(R.string.link_unknown_account_message, current.label)) },
            confirmButton = { TextButton(onClick = links::dismissPrompt) { Text(stringResource(R.string.ok)) } },
        )

        is LinkPrompt.PublicAlbum -> OpenPublicLinkDialog(
            onOpen = links::openPublicAlbum,
            onDismiss = links::dismissPrompt,
            initial = current.link.url,
        )

        null -> Unit
    }
}

/**
 * A public album's link while no account is logged in (SH-6): shown in "Open public link" for the user to open (as
 * iOS), then the album over the login; other links wait for a login.
 */
@Composable
private fun PublicAlbumWithoutAccount(deepLink: String?, onDeepLinkConsumed: () -> Unit) {
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var open by rememberSaveable(stateSaver = PublicAlbumLinkSaver) { mutableStateOf<PublicAlbumLink?>(null) }
    LaunchedEffect(deepLink) {
        val link = deepLink?.let(PublicAlbumLinks::parse) ?: return@LaunchedEffect
        pending = link.url
        onDeepLinkConsumed()
    }
    pending?.let { link ->
        OpenPublicLinkDialog(
            onOpen = {
                pending = null
                open = it
            },
            onDismiss = { pending = null },
            initial = link,
        )
    }
    open?.let { link ->
        BackHandler { open = null }
        PublicAlbumScreenRoute(
            serverUrl = link.serverUrl,
            token = link.token,
            images = rememberPublicAlbumImages(
                link.serverUrl,
                link.token,
                SingletonImageLoader.get(LocalPlatformContext.current),
            ),
            onClose = { open = null },
        )
    }
}

private val PublicAlbumLinkSaver = listSaver<PublicAlbumLink?, String>(
    save = { link -> link?.let { listOf(it.serverUrl, it.token) }.orEmpty() },
    restore = { values -> if (values.size == 2) PublicAlbumLink(values[0], values[1]) else null },
)

/** Closes everything over the main screen (its tabs), for example the viewer (FS-3, "Show in folder"). */
internal fun MutableList<NavKey>.backToHome() {
    val home = indexOfLast { it is HomeRoute }
    if (home < 0) return
    while (lastIndex > home) removeAt(lastIndex)
}

/** Goes where a link leads (SPEC §4.6): from the Library's root, so Back returns to the app's start. */
internal fun MutableList<NavKey>.openLink(
    target: LinkTarget,
    onTab: (MainTab) -> Unit,
    onCollection: (OpenCollection) -> Unit,
) {
    while (size > 1) removeAt(lastIndex)
    when (target) {
        LinkTarget.Home -> onTab(MainTab.LIBRARY)

        is LinkTarget.Photo -> add(ViewerRoute(target.fileId))

        is LinkTarget.Album -> {
            onTab(MainTab.COLLECTIONS)
            onCollection(OpenCollection.Album(target.id))
        }

        is LinkTarget.Memory -> add(MemoryRoute(target.id))

        LinkTarget.OnThisDay -> add(AllMemoriesRoute)

        LinkTarget.Search -> onTab(MainTab.SEARCH)

        is LinkTarget.Place -> {
            onTab(MainTab.COLLECTIONS)
            onCollection(OpenCollection.MapPhotos(MapSelection.OfPlace(target.name)))
        }

        is LinkTarget.Person -> {
            onTab(MainTab.COLLECTIONS)
            onCollection(OpenCollection.Person(target.id))
        }

        LinkTarget.People -> {
            onTab(MainTab.COLLECTIONS)
            onCollection(OpenCollection.People)
        }

        // Over the Library: Back returns to the app.
        is LinkTarget.PublicAlbum -> add(PublicAlbumRoute(target.link.serverUrl, target.link.token))
    }
}

/** A device photo (SPEC §7.18.7) opens from MediaStore; the server's photos in the viewer. */
private fun photoRoute(fileId: Long, album: Long?, folder: String? = null): Route =
    DeviceMediaIds.mediaStoreId(fileId)?.let(::DevicePhotoRoute) ?: ViewerRoute(fileId, album, folder)

/** Screens drawn over the one they were opened from (SPEC §6.2). */
private fun isOverlay(key: NavKey?): Boolean =
    key is ViewerRoute || key is ShareViaNextcloudRoute || key is DevicePhotoRoute || key is SlideshowRoute ||
        key is EditorRoute || key is CompareRoute || key is CollageRoute ||
        key is StickerRoute || key is StickerPackRoute || key is PostcardRoute || key is ThroughTheYearsRoute ||
        key is PublicAlbumRoute

/** The backup screen from a backup notification or the Quick Settings tiles' long press (SPEC §7.18.6). */
private fun MutableList<NavKey>.openBackupScreen(backup: BackupEntry) {
    if (!backup.open) return
    if (lastOrNull() !is BackupScreenRoute) add(BackupScreenRoute)
    backup.onOpenConsumed()
}

/**
 * The backup screen and Settings › Backup link to each other: going to [route] from [from] returns to it when it is
 * right below, instead of stacking the two again and again.
 */
private fun MutableList<NavKey>.toggleBackup(route: Route, from: Route) {
    val below = getOrNull(size - 2)
    if (lastOrNull() == from && below == route) removeAt(size - 1) else add(route)
}

/** "Share as link" (SH-4) where albums can be shared on the server, else null. */
private fun quickShareAction(features: ServerFeatures?, open: (List<Long>) -> Unit): ((List<Long>) -> Unit)? =
    open.takeIf { albumSharingAvailable(features) }

/**
 * What a memory's screen does (ME-4): photos open in the viewer paging through the memory, the slideshow over the
 * screen; "Save as album" where the server has albums ([albums]), "Share as link…" where [onShareLink] can be made.
 */
private fun memoryActions(
    open: (Route) -> Unit,
    albums: Boolean,
    onShareLink: ((List<Long>) -> Unit)?,
    onShareMemory: (List<Long>, String) -> Unit,
    onAddToAlbum: ((List<Long>) -> Unit)?,
    onShareViaNextcloud: ((Long) -> Unit)?,
    tv: Boolean,
) = MemoryDetailActions(
    onOpenPhoto = { fileId, memory -> open(ViewerRoute(fileId, memory = memory)) },
    onPlay = { open(SlideshowRoute(it.id)) },
    // "Show on TV" with Chromecast (gplay, SPEC §7.12).
    onShowOnTv = { memory: Memory -> open(SlideshowRoute(memory.id, tv = true)) }.takeIf { tv },
    onExportVideo = { memory: Memory -> open(SlideshowRoute(memory.id, export = true)) },
    canSaveAsAlbum = albums,
    onShareLink = onShareMemory.takeIf { onShareLink != null },
    onAddToAlbum = onAddToAlbum,
    onShareViaNextcloud = onShareViaNextcloud,
    onSelectionShareLink = onShareLink,
    onOpenYear = { open(YearInReviewRoute(it)) },
)

/** "Share as link" (SH-4) of [fileIds]; [name] is the album's name ("Shared on <date>" without). */
private data class QuickShareRequest(val fileIds: List<Long>, val name: String? = null)

/** The tag picker (SPEC §7.10) while [fileIds] are being tagged. */
@Composable
private fun TagPickerHost(fileIds: List<Long>?, onDismiss: () -> Unit) {
    if (fileIds != null) TagPickerSheet(fileIds = fileIds, onDismiss = onDismiss)
}

/** "Tags…" (SPEC §7.10) where the server has system tags, else null. */
private fun tagsAction(features: ServerFeatures?, open: (List<Long>) -> Unit): ((List<Long>) -> Unit)? =
    open.takeIf { features?.systemTags == true }

/** The photos and the tab the metadata sheet (SPEC §7.16) is open for. */
private data class MetadataEditRequest(val fileIds: List<Long>, val mode: MetadataEditMode)

/** The "Share as link" sheet (SH-4) while [request] is being shared. */
@Composable
private fun QuickShareHost(request: QuickShareRequest?, onDismiss: () -> Unit) {
    if (request != null) QuickShareSheet(fileIds = request.fileIds, onDismiss = onDismiss, name = request.name)
}

/** Above the navigation bar, where the screens' own snackbars are. */
private val MESSAGE_BOTTOM = 80.dp

/** Next to the settings list on wide windows until a setting is chosen (SPEC §6.1). */
@Composable
private fun SettingsPlaceholder() {
    StateMessage(icon = Icons.Outlined.Settings, title = stringResource(R.string.settings_choose))
}
