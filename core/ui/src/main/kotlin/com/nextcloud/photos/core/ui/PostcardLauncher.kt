/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** Opens the postcard editor (SPEC §8) for a photo, by its file id; the app shows it over the screen. */
fun interface PostcardLauncher {
    fun open(fileId: Long)
}

/** The app's [PostcardLauncher]; null where postcards are not available (previews, tests). */
val LocalPostcardLauncher = staticCompositionLocalOf<PostcardLauncher?> { null }
