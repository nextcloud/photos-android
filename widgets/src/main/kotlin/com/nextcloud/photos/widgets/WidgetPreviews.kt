/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets

import android.graphics.Bitmap
import com.nextcloud.photos.core.model.Account

/**
 * The previews widgets show (SPEC §7.22): only those already in the app's preview cache, nothing from the network,
 * so widgets work offline and never wake the server. The app provides it (its image loader's disk cache).
 */
interface WidgetPreviews {
    /** A preview of the photo is on the device. */
    fun has(account: Account, fileId: Long, etag: String): Boolean

    /** The photo's preview decoded to at most [maxEdge] pixels on its longest edge; null when there is none. */
    suspend fun load(account: Account, fileId: Long, etag: String, maxEdge: Int): Bitmap?
}
