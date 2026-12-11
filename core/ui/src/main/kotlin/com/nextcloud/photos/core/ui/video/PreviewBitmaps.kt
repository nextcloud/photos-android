/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui.video

import android.graphics.Bitmap

/**
 * Photos' previews as software bitmaps at most [maxPixels] on their long edge, for videos drawn on a canvas; null when
 * one cannot be loaded (offline, no preview). The app loads them through its image cache.
 */
fun interface PreviewBitmaps {
    suspend fun load(fileId: Long, etag: String, maxPixels: Int): Bitmap?

    companion object {
        /** Nothing loads (previews, tests). */
        val None = PreviewBitmaps { _, _, _ -> null }
    }
}
