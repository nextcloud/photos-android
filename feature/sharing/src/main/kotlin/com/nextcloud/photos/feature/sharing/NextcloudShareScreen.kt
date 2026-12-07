/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.sharing

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.NoEncryption
import androidx.compose.material.icons.outlined.PersonAddDisabled
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nextcloud.android.common.ui.share.ShareScreen
import com.nextcloud.android.common.ui.share.repository.ShareRepository
import com.nextcloud.android.common.ui.share.viewmodel.ShareViewModel
import com.nextcloud.android.common.ui.share.viewmodel.ShareViewModelFactory
import com.nextcloud.photos.core.designsystem.StateBanner
import com.nextcloud.photos.core.designsystem.StateMessage

/**
 * "Share via Nextcloud" for one photo or video, or a folder with its [name] (SPEC §7.6 SH-7, FS-1): the android-common
 * share screen (shares of the file, adding and changing them, copying links) under a bar with the file's name. Not the
 * same as "Share", which hands the original to other apps through the system share sheet.
 */
@Composable
fun NextcloudShareRoute(
    fileId: Long,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    name: String? = null,
    viewModel: NextcloudShareViewModel =
        hiltViewModel<NextcloudShareViewModel, NextcloudShareViewModel.Factory>(key = "nextcloud-share-$fileId") {
            it.create(fileId, name)
        },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    NextcloudShareScreen(state, onClose, modifier) {
        viewModel.repository?.let { repository -> NextcloudShares(state, repository) }
    }
}

/** The android-common screen for [state]'s file, with its own view model in this screen's store. */
@Composable
fun NextcloudShares(state: NextcloudShareUiState, repository: ShareRepository) {
    val shares: ShareViewModel = viewModel(
        key = "nextcloud-shares-${state.sourceId}",
        factory = ShareViewModelFactory(state.sourceId, state.allowLinks) { repository },
    )
    ShareScreen(shares, state.internalLink, Modifier.fillMaxSize())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NextcloudShareScreen(
    state: NextcloudShareUiState,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    shares: @Composable () -> Unit,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.nextcloud_share_close),
                        )
                    }
                },
                title = {
                    Column {
                        Text(stringResource(R.string.nextcloud_share_title))
                        if (state.name.isNotEmpty()) {
                            Text(
                                state.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (state.status) {
                NextcloudShareUiState.Status.LOADING -> CircularProgressIndicator(Modifier.align(Alignment.Center))

                NextcloudShareUiState.Status.UNAVAILABLE -> StateMessage(
                    icon = Icons.Outlined.PersonAddDisabled,
                    title = stringResource(R.string.nextcloud_share_unavailable),
                    message = stringResource(R.string.nextcloud_share_unavailable_message),
                )

                NextcloudShareUiState.Status.READY -> Column(Modifier.fillMaxSize()) {
                    if (!state.allowLinks) {
                        StateBanner(Icons.Outlined.LinkOff, stringResource(R.string.nextcloud_share_links_managed))
                    } else if (state.unencrypted) {
                        StateBanner(Icons.Outlined.NoEncryption, stringResource(R.string.nextcloud_share_http))
                    }
                    Box(Modifier.weight(1f)) { shares() }
                }
            }
        }
    }
}
