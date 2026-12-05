/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import android.os.Build
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import com.nextcloud.photos.core.model.MediaItem
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * The original of one viewer page (SPEC §5.4): needed once the zoom shows more pixels than the 4096 preview has;
 * loaded then by itself when "Load originals automatically" allows it on this network, else after "Show original".
 * Formats Android cannot decode in parts keep the preview and are not downloaded.
 */
@Stable
internal class OriginalState(private val item: MediaItem, private val zoom: ZoomState) {
    /** The page's size, for how large the photo is drawn. */
    var container by mutableStateOf(Size.Zero)

    var source by mutableStateOf<RegionSource?>(null)
        internal set

    /** 0..1 while the original downloads, null otherwise. */
    var progress by mutableStateOf<Float?>(null)
        internal set

    /** The user asked for the original, or it loads by itself. */
    var requested by mutableStateOf(false)

    /** Downloaded but Android could not open it, or the download failed: the preview stays. */
    var failed by mutableStateOf(false)
        internal set

    private val decodable = RegionDecoding.supported(item.mimeType, Build.VERSION.SDK_INT)

    /** The zoom shows more than the preview: the original is sharper. */
    val needed by derivedStateOf {
        val size = source?.size ?: itemSize()
        decodable && size != null && OriginalTiles.beyondPreview(container, size, zoom.scale)
    }

    /** "Show original" is offered while it is needed and not yet there. */
    val offered by derivedStateOf { needed && source == null && progress == null && (!requested || failed) }

    private fun itemSize(): IntSize? {
        val width = item.width ?: return null
        val height = item.height ?: return null
        return IntSize(width, height)
    }
}

/** Loads the original of [item] while [OriginalState.needed] on the [current] page, by itself when [automatic]. */
@Composable
internal fun rememberOriginal(
    item: MediaItem,
    zoom: ZoomState,
    current: Boolean,
    automatic: Boolean,
    load: suspend (MediaItem, (Float) -> Unit) -> File?,
): OriginalState {
    val state = remember(item.fileId, item.etag) { OriginalState(item, zoom) }
    val isCurrent by rememberUpdatedState(current)
    val isAutomatic by rememberUpdatedState(automatic)
    val loader by rememberUpdatedState(load)
    // Once started the download finishes even when the zoom goes back; it is cancelled with the page.
    LaunchedEffect(state) {
        while (state.source == null) {
            snapshotFlow {
                isCurrent && state.needed && (isAutomatic || state.requested) && !state.failed
            }.first { it }
            state.requested = true
            state.progress = 0f
            val file = loader(item) { state.progress = it }
            state.source = file?.let { RegionSource.open(it) }
            state.failed = state.source == null
            state.progress = null
        }
    }
    DisposableEffect(state) { onDispose { state.source?.close() } }
    return state
}

/** "Show original" over a zoomed photo, with the download's progress (SPEC §5.4). */
@Composable
internal fun OriginalChip(state: OriginalState, modifier: Modifier = Modifier) {
    val progress = state.progress
    if (!state.offered && progress == null) return
    AssistChip(
        onClick = {
            state.failed = false
            state.requested = true
        },
        enabled = progress == null,
        label = {
            Text(
                stringResource(
                    if (progress ==
                        null
                    ) {
                        R.string.viewer_show_original
                    } else {
                        R.string.viewer_loading_original
                    },
                ),
            )
        },
        leadingIcon = {
            if (progress == null) {
                Icon(Icons.Outlined.HighQuality, contentDescription = null)
            } else {
                CircularProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.size(AssistChipDefaults.IconSize),
                    color = Color.White,
                )
            }
        },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = Color.Black.copy(alpha = CHIP_ALPHA),
            labelColor = Color.White,
            leadingIconContentColor = Color.White,
            disabledContainerColor = Color.Black.copy(alpha = CHIP_ALPHA),
            disabledLabelColor = Color.White,
            disabledLeadingIconContentColor = Color.White,
        ),
        border = null,
        modifier = modifier,
    )
}

private const val CHIP_ALPHA = 0.5f
