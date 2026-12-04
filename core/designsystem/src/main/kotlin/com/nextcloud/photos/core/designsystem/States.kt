/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * An empty, offline or error state filling the screen (SPEC §6.3): icon, title, message and one action. Laid out like
 * android-common's `ContentUnavailableView`, with the action that SPEC §15.2 adds to it. Scrolls, so that pull to
 * refresh also works on it and large fonts fit.
 */
@Composable
fun StateMessage(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    action: StateAction? = null,
) {
    Box(modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.widthIn(max = MAX_WIDTH).padding(CONTENT_PADDING),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(ICON_SIZE),
            )
            Spacer(Modifier.height(ICON_SPACING))
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            message?.let {
                Spacer(Modifier.height(TEXT_SPACING))
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            action?.let {
                Spacer(Modifier.height(ACTION_SPACING))
                FilledTonalButton(onClick = it.onClick) { Text(it.label) }
            }
        }
    }
}

/**
 * A strip above the content, not a dialog (SPEC §6.3): "You're offline" while cached photos show, or a sync error with
 * "Try again".
 *
 * @param error error colours instead of the neutral ones of the offline banner
 */
@Composable
fun StateBanner(
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    action: StateAction? = null,
    error: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val container = if (error) colors.errorContainer else colors.secondaryContainer
    val content = if (error) colors.onErrorContainer else colors.onSecondaryContainer
    BannerSurface(container, content, modifier) {
        Row(
            modifier = Modifier.padding(start = BANNER_PADDING, end = BANNER_PADDING / 2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BANNER_PADDING),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(BANNER_ICON_SIZE))
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(vertical = BANNER_PADDING),
            )
            action?.let {
                TextButton(onClick = it.onClick) { Text(it.label, color = content) }
            }
        }
    }
}

@Composable
private fun BannerSurface(container: Color, content: Color, modifier: Modifier, body: @Composable () -> Unit) {
    Surface(
        color = container,
        contentColor = content,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth().padding(horizontal = BANNER_MARGIN, vertical = BANNER_MARGIN / 2),
        content = body,
    )
}

private val MAX_WIDTH = 480.dp
private val CONTENT_PADDING = 32.dp
private val ICON_SIZE = 64.dp
private val ICON_SPACING = 16.dp
private val TEXT_SPACING = 8.dp
private val ACTION_SPACING = 24.dp
private val BANNER_PADDING = 12.dp
private val BANNER_MARGIN = 12.dp
private val BANNER_ICON_SIZE = 20.dp

@ThemePreviews
@Composable
private fun StateMessagePreview() {
    PhotosTheme {
        Surface {
            StateMessage(
                icon = Icons.Outlined.PhotoLibrary,
                title = "No photos yet",
                message = "Photos and videos in your timeline folders appear here.",
                action = StateAction("Sync now") {},
            )
        }
    }
}

@ThemePreviews
@Composable
private fun StateBannerPreview() {
    PhotosTheme {
        Surface {
            StateBanner(Icons.Outlined.CloudOff, "You're offline. Showing the photos saved on this device.")
        }
    }
}
