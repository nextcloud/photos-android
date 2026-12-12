/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** Opens "Make sticker" (SPEC §8) for a photo, by its file id; the app shows it over the screen. */
fun interface StickerLauncher {
    fun open(fileId: Long)
}

/** The app's [StickerLauncher]; null where stickers are not available (previews, tests). */
val LocalStickerLauncher = staticCompositionLocalOf<StickerLauncher?> { null }

/** Opens "Make sticker pack" (SPEC §8) for a named person; the app shows it over the screen. */
fun interface StickerPackLauncher {
    fun open(person: String)
}

/** The app's [StickerPackLauncher]; null where sticker packs are not available (previews, tests). */
val LocalStickerPackLauncher = staticCompositionLocalOf<StickerPackLauncher?> { null }

/** Opens "Through the years" (SPEC §8) for a named person; the app shows it over the screen. */
fun interface ThroughTheYearsLauncher {
    fun open(person: String)
}

/** The app's [ThroughTheYearsLauncher]; null where the film is not available (previews, tests). */
val LocalThroughTheYearsLauncher = staticCompositionLocalOf<ThroughTheYearsLauncher?> { null }
