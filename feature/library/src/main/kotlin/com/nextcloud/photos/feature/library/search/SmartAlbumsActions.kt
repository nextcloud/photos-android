/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.search

import com.nextcloud.photos.core.model.SmartAlbum

/** What the smart albums list does (SR-5). */
data class SmartAlbumsActions(
    val onOpen: (SmartAlbum) -> Unit = {},
    val onBack: () -> Unit = {},
    val onRename: (id: String, name: String) -> Unit = { _, _ -> },
    val onDelete: (id: String) -> Unit = {},
)
