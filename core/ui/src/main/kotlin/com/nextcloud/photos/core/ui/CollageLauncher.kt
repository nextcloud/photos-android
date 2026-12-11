/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** What a collage or card is made of (SPEC §8, as iOS §15.8.3 `CollageRequest`). */
sealed interface CollageSource {
    /** Selected photos in the order chosen (1–12; videos are left out). */
    data class Selection(val fileIds: List<Long>) : CollageSource

    /** An album's best photos with its title. */
    data class Album(val albumId: Long) : CollageSource

    /** A memory as a card: its best photos, its title and dates. */
    data class Memory(val memoryId: String) : CollageSource
}

/** Opens the collage editor (SPEC §8); the app shows it over the screen. */
fun interface CollageLauncher {
    fun open(source: CollageSource)

    companion object {
        /** A collage from a selection holds 1 to 12 photos (as iOS). */
        val COUNT = 1..12
    }
}

/** The app's [CollageLauncher]; null where the collage editor is not available (previews, tests). */
val LocalCollageLauncher = staticCompositionLocalOf<CollageLauncher?> { null }
