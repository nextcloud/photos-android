/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.nextcloud.photos.core.model.MetadataEditMode

/**
 * Opens "Adjust date and time…" or "Set location…" (SPEC §7.16) for some photos, over the screen it is called from;
 * the app provides it, the grid's selection, the viewer and its info pane call it.
 */
fun interface MetadataEditLauncher {
    fun open(fileIds: List<Long>, mode: MetadataEditMode)
}

/** The app's [MetadataEditLauncher]; none (previews, tests): the actions are not shown. */
val LocalMetadataEditLauncher = staticCompositionLocalOf<MetadataEditLauncher?> { null }
