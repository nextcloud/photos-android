/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.shortcuts

import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.Album

/**
 * The launcher's album shortcuts (SPEC §7.23): the most recently opened albums are dynamic shortcuts, and an album can
 * be pinned to the home screen. Implemented by the `shortcuts` module.
 */
interface AlbumShortcuts {
    /** The launcher can pin shortcuts (asks the user). */
    val pinSupported: Boolean

    /** [album] of [account] was opened: it becomes the first recent album. */
    suspend fun opened(account: Account, album: Album)

    /** Asks the launcher to pin a shortcut of [album]; false when it cannot. */
    fun pin(account: Account, album: Album): Boolean
}
