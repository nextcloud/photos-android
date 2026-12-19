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
    /** What "Make available offline" keeps of a photo (SPEC §7.19, as iOS §7.19); videos are always originals. */
    val offlineQuality: OfflineQuality = OfflineQuality.ORIGINALS,
    /** Offline files download only on networks that are not metered (SPEC §7.19, as iOS "Download only on Wi-Fi"). */
    val offlineWifiOnly: Boolean = true,
    /** The preview cache's size limit in bytes (SPEC §5.4, Settings › Storage). */
    val previewCacheLimit: Long = DEFAULT_PREVIEW_CACHE_LIMIT,
    /** The album list's order (AL-1), on the device; servers with the setting keep it there (`albumsSortOrder`). */
    val albumsSortOrder: AlbumSortOrder = AlbumSortOrder.DEFAULT,
    /** The order of an album's photos (AL-2), as [albumsSortOrder] (`albumPhotosSortOrder`). */
    val albumPhotosSortOrder: AlbumPhotosSortOrder = AlbumPhotosSortOrder.DEFAULT,
    /** The memories at the top of the Library (TL-3, as iOS "Show memories"); on by default. */
    val showMemories: Boolean = true,
    /**
     * The name of the audio file chosen as music for memory slideshows (ME-4), or null for none (the default). The
     * file itself stays on the device, outside Android backup.
     */
    val slideshowMusic: String? = null,
    /** App lock (SPEC §7.25): the device's biometrics or screen lock before the app shows anything; off by default. */
    val appLock: Boolean = false,
    /** How long the app may be in the background before app lock asks again. */
    val appLockTimeout: AppLockTimeout = AppLockTimeout.IMMEDIATELY,
    /** While app lock is on, the recent apps show no picture of the app (FLAG_SECURE, which also stops screenshots). */
    val appLockHideInRecents: Boolean = true,
    /**
     * "Recognize what's in photos" (SR-7, as iOS Settings › Search): labels and text recognised on the device in the
     * cached previews, for search. Off by default; only offered where the build can recognise (gplay).
     */
    val recognizeContent: Boolean = false,
    /** After a rating or flag key the next photo is selected or shown (SPEC §7.8 ratings, as iOS). */
    val cullingAutoAdvance: Boolean = true,
    /**
     * "Find similar photos" (SPEC §7.15, as iOS Settings › Search): photos are compared on this device for Clean up's
     * similar shots. On by default; off deletes what was compared.
     */
    val findSimilar: Boolean = true,
) {
    companion object {
        /** Decimal, as Android shows sizes ("2 GB"). */
        private const val GB = 1_000_000_000L

        /** SPEC §5.4: 2 GB by default. */
        const val DEFAULT_PREVIEW_CACHE_LIMIT = 2 * GB

        /** The limits Settings › Storage offers. */
        val PREVIEW_CACHE_LIMITS = listOf(GB / 2, GB, 2 * GB, 5 * GB, 10 * GB)
    }
}

/**
 * What "Make available offline" downloads of a photo (SPEC §7.19): the original, or the 4096 px preview, which is far
 * smaller and fills any screen. Videos are kept as originals either way: a still would not play offline.
 */
enum class OfflineQuality { ORIGINALS, LARGE_PREVIEWS }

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
