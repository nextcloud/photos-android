/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow

/**
 * The viewer for a local file (SPEC §7.24): the photo with pinch and double-tap zoom, or the video with its controls;
 * a tap shows or hides the bar with the name and "Upload to Nextcloud".
 *
 * @param image draws the photo (the app's image loader)
 * @param onUpload null while there is no account to upload to
 * @param subtitle below the name: a device photo's backup state (SPEC §7.18.7)
 * @param uploadLabel what the upload button does ("Upload to Nextcloud", "Back up now")
 * @param onDelete deletes the file from the device (a device photo, SPEC §7.18.7); null: not offered
 * @param deleteLabel what the delete button says ("Delete from this phone")
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalFileScreen(
    file: LocalFile,
    image: @Composable (Modifier) -> Unit,
    onClose: () -> Unit,
    onUpload: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    uploadLabel: String = stringResource(R.string.viewer_upload),
    onDelete: (() -> Unit)? = null,
    deleteLabel: String = "",
) {
    var chrome by rememberSaveable { mutableStateOf(true) }
    Box(modifier.fillMaxSize().background(Color.Black)) {
        if (file.isVideo) {
            VideoPlayer(
                url = file.uri,
                client = null,
                playing = true,
                modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            )
        } else {
            val zoom = remember(file.uri) { ZoomState() }
            Box(
                Modifier.fillMaxSize().zoomable(zoom, onTap = {
                    chrome = !chrome
                }),
                contentAlignment = Alignment.Center,
            ) {
                image(Modifier.fillMaxSize())
            }
        }
        AnimatedVisibility(chrome || file.isVideo, enter = fadeIn(), exit = fadeOut()) {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = CHROME_ALPHA),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
                title = {
                    Column {
                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        subtitle?.let {
                            Text(
                                it,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.viewer_close),
                        )
                    }
                },
                actions = {
                    if (onUpload != null) {
                        IconButton(onClick = onUpload) {
                            Icon(
                                Icons.Outlined.CloudUpload,
                                contentDescription = uploadLabel,
                            )
                        }
                    }
                    if (onDelete != null) {
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Outlined.Delete, contentDescription = deleteLabel)
                        }
                    }
                },
            )
        }
    }
}

private const val CHROME_ALPHA = 0.4f
