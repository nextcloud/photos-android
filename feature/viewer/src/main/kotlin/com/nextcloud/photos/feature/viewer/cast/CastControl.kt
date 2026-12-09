/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.cast

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.data.cast.CastDevice
import com.nextcloud.photos.core.data.cast.CastState
import com.nextcloud.photos.core.data.cast.showsButton
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.feature.viewer.R

/** The Cast button's state, and what it opens (the device picker). */
class CastControl(val state: CastState, val onPick: () -> Unit) {
    companion object {
        /** No Cast: no button. */
        val None = CastControl(CastState.Unsupported) {}
    }
}

/**
 * The Cast button of the viewer's top bar and the slideshow (SPEC §7.2): shown only while a Chromecast is found on the
 * network or connected; filled while casting. Nothing in builds without Cast.
 */
@Composable
fun CastButton(
    state: CastState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
) {
    if (!state.showsButton) return
    IconButton(onClick = onClick, modifier = modifier, colors = colors) {
        when (state) {
            is CastState.Connecting -> {
                val connecting = stringResource(R.string.cast_button_connecting, state.device)
                CircularProgressIndicator(
                    Modifier.size(PROGRESS_SIZE).semantics { contentDescription = connecting },
                    color = colors.contentColor,
                    strokeWidth = 2.dp,
                )
            }

            is CastState.Connected -> Icon(
                Icons.Default.CastConnected,
                contentDescription = stringResource(R.string.cast_button_connected, state.device),
            )

            else -> Icon(Icons.Default.Cast, contentDescription = stringResource(R.string.cast_button))
        }
    }
}

/**
 * "Show on TV": the devices found, or, while casting, the device with "Stop casting". It closes once a device was
 * chosen; a connection that ends closes it too.
 */
@Composable
fun CastDevicePicker(
    state: CastState,
    onConnect: (CastDevice) -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (state is CastState.Unsupported) return
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Cast, contentDescription = null) },
        title = {
            Text(
                when (state) {
                    is CastState.Connected -> state.device
                    is CastState.Connecting -> state.device
                    else -> stringResource(R.string.cast_pick_title)
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state) {
                    is CastState.Available -> state.devices.forEach { device ->
                        DeviceRow(device) {
                            onConnect(device)
                            onDismiss()
                        }
                    }

                    is CastState.Connected -> Text(stringResource(R.string.cast_button_connected, state.device))

                    is CastState.Connecting -> Text(stringResource(R.string.cast_button_connecting, state.device))

                    else -> Searching()
                }
                if (state !is CastState.Connected) {
                    Text(
                        stringResource(R.string.cast_pick_privacy),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (state is CastState.Connected || state is CastState.Connecting) {
                TextButton(onClick = {
                    onDisconnect()
                    onDismiss()
                }) { Text(stringResource(R.string.cast_stop)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cast_cancel)) } },
    )
}

@Composable
private fun DeviceRow(device: CastDevice, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(device.name) },
        supportingContent = device.description?.takeIf { it.isNotBlank() }?.let { { Text(it) } },
        leadingContent = { Icon(Icons.Outlined.Tv, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
    )
}

@Composable
private fun Searching() {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(PROGRESS_SIZE), strokeWidth = 2.dp)
        Text(stringResource(R.string.cast_pick_searching))
    }
}

/** A video page while casting: it plays on the TV, not on the phone. */
@Composable
fun CastingMessage(device: String, modifier: Modifier = Modifier) {
    PhotosTheme(darkTheme = true) {
        Column(
            modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                Icons.Default.CastConnected,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(MESSAGE_ICON),
            )
            Text(
                stringResource(R.string.cast_playing_on, device),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

/** Looks for Chromecasts while the screen with the button is shown. */
@Composable
fun CastDiscovery(start: () -> AutoCloseable) {
    DisposableEffect(Unit) {
        val discovery = start()
        onDispose { discovery.close() }
    }
}

private val PROGRESS_SIZE = 20.dp
private val MESSAGE_ICON = 48.dp
