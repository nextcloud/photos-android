/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/** One tile of the timeline grid: what a tile needs, without the full [MediaItem]. */
data class TimelineEntry(
    val fileId: Long,
    val captureTime: Long,
    val kind: MediaKind,
    val mimeType: String,
    val etag: String,
    val width: Int?,
    val height: Int?,
    val favorite: Boolean,
    val isLivePhoto: Boolean,
    val blurHash: String?,
)
