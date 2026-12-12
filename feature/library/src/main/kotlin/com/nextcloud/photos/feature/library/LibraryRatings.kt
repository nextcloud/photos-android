/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.PhotoAlbum
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.data.library.SyncStatus
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.StateAction
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.CullingFilter
import com.nextcloud.photos.core.model.CullingTags
import com.nextcloud.photos.core.model.DeviceBackup
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.MapSelection
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.MetadataEditMode
import com.nextcloud.photos.core.model.TimelineFilter
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.ui.CollageSource
import com.nextcloud.photos.core.ui.CullingProblemDialog
import com.nextcloud.photos.core.ui.CullingSubmenu
import com.nextcloud.photos.core.ui.CullingViewModel
import com.nextcloud.photos.core.ui.FailureBanner
import com.nextcloud.photos.core.ui.FailureMessage
import com.nextcloud.photos.core.ui.LocalCollageLauncher
import com.nextcloud.photos.core.ui.LocalCompareLauncher
import com.nextcloud.photos.core.ui.LocalMetadataEditLauncher
import com.nextcloud.photos.core.ui.OfflineBanner
import com.nextcloud.photos.core.ui.OfflineMessage
import com.nextcloud.photos.core.ui.ProvidePaletteSelection
import com.nextcloud.photos.core.ui.rememberMediaActions
import com.nextcloud.photos.feature.library.grid.GridZoom
import com.nextcloud.photos.feature.library.grid.TileImageLoader
import com.nextcloud.photos.feature.library.grid.TimelineGrid
import com.nextcloud.photos.feature.library.grid.alsoOnBind
import com.nextcloud.photos.feature.library.grid.rememberHeaderLabels
import com.nextcloud.photos.feature.library.zoom.LibraryZoomContent
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The Library's "Ratings and flags" filter and "Delete rejected…" (SPEC §7.8); null where they are not offered. */
class LibraryRatings(
    val filter: CullingFilter,
    /** The server keeps ratings (system tags). */
    val available: Boolean,
    val autoAdvance: Boolean = true,
    val onFilter: (CullingFilter) -> Unit = {},
    val onAutoAdvance: (Boolean) -> Unit = {},
    val onDeleteRejected: () -> Unit = {},
    val onConfirmDeleteRejected: () -> Unit = {},
    val onDismissDeleteRejected: () -> Unit = {},
    /** "Hide partner photos" (SH-8); null without partner folders. */
    val partners: LibraryPartnerPhotos? = null,
)

/** Partner photos (SH-8) are [shown] in the Library; the filter menu's "Hide partner photos" changes it. */
class LibraryPartnerPhotos(val shown: Boolean, val onShown: (Boolean) -> Unit)

/**
 * The Library's filter menu (TL-1; SPEC §7.8 as iOS's `LibraryFilterMenu`): the kind of item and, where the server
 * keeps ratings and flags, "Ratings and flags" with its choices, "Auto-advance after rating" and "Delete rejected…" in
 * the menu's place. While a ratings filter is on, the button shows a dot.
 */
@Composable
internal fun FilterMenu(filter: TimelineFilter, onFilter: (TimelineFilter) -> Unit, ratings: LibraryRatings?) {
    var open by remember { mutableStateOf(false) }
    var ratingsOpen by remember { mutableStateOf(false) }
    val active = ratings != null && ratings.filter != CullingFilter.All
    IconButton(onClick = { open = true }) {
        BadgedBox(badge = { if (active) Badge() }) {
            Icon(
                Icons.Outlined.FilterList,
                contentDescription = stringResource(
                    if (active) R.string.library_filter_active else R.string.library_filter,
                ),
            )
        }
    }
    val close = {
        open = false
        ratingsOpen = false
    }
    DropdownMenu(expanded = open, onDismissRequest = close) {
        if (ratings != null && ratingsOpen) {
            RatingsItems(ratings, onBack = { ratingsOpen = false }, onDone = close)
            return@DropdownMenu
        }
        TimelineFilter.entries.forEach { option ->
            DropdownMenuItem(
                text = { Text(stringResource(option.label())) },
                leadingIcon = { RadioButton(selected = option == filter, onClick = null) },
                onClick = {
                    close()
                    onFilter(option)
                },
            )
        }
        // Ratings and flags need system tags on the server (SPEC §7.8); kept while a filter is on, to turn it off.
        if (ratings != null && (ratings.available || active)) {
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.library_ratings_menu)) },
                leadingIcon = { Icon(if (active) Icons.Filled.Star else Icons.Outlined.StarOutline, null) },
                trailingIcon = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                onClick = { ratingsOpen = true },
            )
        }
        // Partner sharing (SH-8, as iOS): the account's setting, also in Settings › Partner sharing.
        ratings?.partners?.let { partners ->
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.library_hide_partner_photos)) },
                leadingIcon = { Checkbox(checked = !partners.shown, onCheckedChange = null) },
                onClick = {
                    close()
                    partners.onShown(!partners.shown)
                },
            )
        }
        if (filter != TimelineFilter.ALL || active) {
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.library_filter_clear_all)) },
                leadingIcon = { Icon(Icons.Outlined.Clear, null) },
                onClick = {
                    close()
                    onFilter(TimelineFilter.ALL)
                    ratings?.onFilter?.invoke(CullingFilter.All)
                },
            )
        }
    }
}

/** The ratings filter's choices (as iOS `cullingChoices`), grouped as there. */
internal val CULLING_CHOICES: List<List<CullingFilter>> = listOf(
    listOf(CullingFilter.All),
    listOf(CullingFilter.Picks, CullingFilter.Unflagged, CullingFilter.NotRejected, CullingFilter.Rejected),
    (1..CullingTags.MAX_RATING).map { CullingFilter.Rating(it) } + CullingFilter.Unrated,
)

@Composable
private fun RatingsItems(ratings: LibraryRatings, onBack: () -> Unit, onDone: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(R.string.library_ratings_menu)) },
        leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.library_back)) },
        onClick = onBack,
    )
    CULLING_CHOICES.forEach { group ->
        HorizontalDivider()
        group.forEach { choice ->
            DropdownMenuItem(
                text = { Text(cullingFilterTitle(choice)) },
                leadingIcon = { RadioButton(selected = choice == ratings.filter, onClick = null) },
                onClick = {
                    onDone()
                    ratings.onFilter(choice)
                },
            )
        }
    }
    HorizontalDivider()
    DropdownMenuItem(
        text = { Text(stringResource(R.string.library_culling_auto_advance)) },
        leadingIcon = { Checkbox(checked = ratings.autoAdvance, onCheckedChange = null) },
        onClick = { ratings.onAutoAdvance(!ratings.autoAdvance) },
    )
    if (ratings.available) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.library_delete_rejected), color = MaterialTheme.colorScheme.error) },
            leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
            onClick = {
                onDone()
                ratings.onDeleteRejected()
            },
        )
    }
}

/** "Picks", "Hide rejected", "3 stars or more"… (as iOS `CullingWording.filterTitle`). */
@Composable
internal fun cullingFilterTitle(filter: CullingFilter): String = when (filter) {
    CullingFilter.All -> stringResource(R.string.library_filter_all)

    CullingFilter.Picks -> stringResource(R.string.library_culling_picks)

    CullingFilter.Rejected -> stringResource(R.string.library_culling_rejected)

    CullingFilter.Unflagged -> stringResource(R.string.library_culling_unflagged)

    CullingFilter.NotRejected -> stringResource(R.string.library_culling_hide_rejected)

    is CullingFilter.Rating -> pluralStringResource(
        R.plurals.library_culling_stars_or_more,
        filter.atLeast,
        filter.atLeast,
    )

    CullingFilter.Unrated -> stringResource(R.string.library_culling_unrated)
}

/** "Delete rejected…": the confirmation, or that there is nothing rejected (as iOS `DeleteRejectedConfirmation`). */
@Composable
internal fun DeleteRejectedDialog(prompt: RejectedPrompt, ratings: LibraryRatings) {
    when (prompt) {
        RejectedPrompt.NoneRejected -> AlertDialog(
            onDismissRequest = ratings.onDismissDeleteRejected,
            title = { Text(stringResource(R.string.library_no_rejected_title)) },
            text = { Text(stringResource(R.string.library_no_rejected_message)) },
            confirmButton = {
                TextButton(onClick = ratings.onDismissDeleteRejected) { Text(stringResource(R.string.library_ok)) }
            },
        )

        is RejectedPrompt.Confirm -> AlertDialog(
            onDismissRequest = ratings.onDismissDeleteRejected,
            title = {
                Text(
                    pluralStringResource(
                        R.plurals.library_delete_rejected_title,
                        prompt.fileIds.size,
                        prompt.fileIds.size,
                    ),
                )
            },
            text = { Text(stringResource(R.string.library_delete_rejected_message)) },
            confirmButton = {
                TextButton(onClick = ratings.onConfirmDeleteRejected) {
                    Text(stringResource(R.string.library_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = ratings.onDismissDeleteRejected) { Text(stringResource(R.string.library_cancel)) }
            },
        )
    }
}
