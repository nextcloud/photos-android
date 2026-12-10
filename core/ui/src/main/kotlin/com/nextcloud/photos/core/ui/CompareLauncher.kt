/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** Opens the compare view (SPEC §7.8) for 2–4 photos, by their file ids; the app shows it over the screen. */
fun interface CompareLauncher {
    fun open(fileIds: List<Long>)

    companion object {
        /** Compare takes 2 to 4 photos (as iOS: more would make each too small to judge). */
        val COUNT = 2..4
    }
}

/** The app's [CompareLauncher]; null where the compare view is not available (previews, tests). */
val LocalCompareLauncher = staticCompositionLocalOf<CompareLauncher?> { null }
