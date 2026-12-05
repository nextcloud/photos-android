/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/** App settings that are not account data (SPEC §7.25). The only data allowed into Android backup (SPEC §12). */
data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val colors: ColorMode = ColorMode.SERVER,
    /** TL-6 "Stack similar photos", on by default. */
    val stackSimilar: Boolean = true,
    /** The Library's zoom level, remembered on the device (SPEC §6.4, as iOS §15.5 `libraryZoomLevel`). */
    val libraryZoomLevel: LibraryZoomLevel = LibraryZoomLevel.ALL,
    /** "Load originals automatically" beyond the 4096 preview (SPEC §5.4, as iOS §7.25); off by default. */
    val loadOriginals: LoadOriginals = LoadOriginals.NEVER,
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Accent colours from the server theme or from the device (Material You, Android 12+). */
enum class ColorMode { SERVER, DEVICE }

/** The Library's zoom levels (SPEC §6.4, as iOS §15.5): years, months and days as cards, and all photos as the grid. */
enum class LibraryZoomLevel { YEARS, MONTHS, DAYS, ALL }

/**
 * When the viewer loads a photo's original by itself once the zoom goes beyond the 4096 preview (SPEC §5.4): on
 * networks that are not metered (Wi-Fi, Ethernet), on every network, or never. Without it the viewer offers
 * "Show original", which loads it on any network because the user asked.
 */
enum class LoadOriginals {
    WIFI,
    ALWAYS,
    NEVER,
    ;

    /** Whether the original loads without asking, on a network that is [metered] or not. */
    fun automatic(metered: Boolean): Boolean = when (this) {
        WIFI -> !metered
        ALWAYS -> true
        NEVER -> false
    }
}
