/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupState

/** "Not backed up yet" (SPEC §7.18.6): the device's photos that are not on the server, newest first. */
@Composable
fun NotBackedUpRoute(
    thumbnail: DeviceThumbnail,
    onBack: () -> Unit,
    onOpen: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: NotBackedUpViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    NotBackedUpScreen(
        state = state,
        thumbnail = thumbnail,
        onBack = onBack,
        onOpen = onOpen,
        onBackUpNow = viewModel::backUpNow,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotBackedUpScreen(
    state: NotBackedUpState,
    thumbnail: DeviceThumbnail,
    onBack: () -> Unit,
    onOpen: (Long) -> Unit,
    onBackUpNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (state.items.isEmpty()) {
                            stringResource(R.string.backup_overview_not_backed_up)
                        } else {
                            val count = state.items.size
                            pluralStringResource(R.plurals.backup_not_backed_up_title, count, count)
                        },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.backup_back),
                        )
                    }
                },
                actions = {
                    if (state.items.isNotEmpty() && state.canBackUp) {
                        TextButton(onClick = onBackUpNow) { Text(stringResource(R.string.backup_run_now)) }
                    }
                },
            )
        },
    ) { padding ->
        if (state.loaded && state.items.isEmpty()) {
            StateMessage(
                icon = Icons.Outlined.CloudDone,
                title = stringResource(R.string.backup_overview_not_backed_up_none),
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(TILE_MIN),
            contentPadding = PaddingValues(2.dp),
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            items(state.items, key = { it.rowId }) { item ->
                val description = stringResource(badgeText(item))
                Box(
                    Modifier
                        .padding(1.dp)
                        .aspectRatio(1f)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { item.mediaStoreId?.let(onOpen) }
                        .semantics { contentDescription = "${item.displayName}, $description" },
                ) {
                    thumbnail.Draw(item, Modifier.fillMaxSize())
                    if (item.video) Badge(Icons.Outlined.Videocam, Alignment.BottomStart)
                    Badge(badgeIcon(item), Alignment.TopEnd)
                }
            }
        }
    }
}

@Composable
private fun BoxScope.Badge(icon: ImageVector, alignment: Alignment) {
    Icon(
        icon,
        contentDescription = null,
        tint = Color.White,
        modifier = Modifier
            .align(alignment)
            .padding(4.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = BADGE_ALPHA))
            .padding(2.dp)
            .size(BADGE_SIZE),
    )
}

private fun badgeIcon(item: BackupLedgerItem): ImageVector = when (item.state) {
    BackupState.UPLOADING -> Icons.Outlined.CloudUpload
    BackupState.FAILED -> Icons.Outlined.ErrorOutline
    else -> Icons.Outlined.CloudOff
}

/** What a device photo's badge says (SPEC §7.18.7), for TalkBack and the viewer. */
fun badgeText(item: BackupLedgerItem): Int = when (item.state) {
    BackupState.UPLOADING -> R.string.backup_item_uploading
    BackupState.FAILED -> R.string.backup_item_failed
    BackupState.UPLOADED, BackupState.MATCHED -> R.string.backup_item_backed_up
    else -> R.string.backup_item_not_backed_up
}

private val TILE_MIN = 96.dp
private val BADGE_SIZE = 16.dp
private const val BADGE_ALPHA = 0.45f
