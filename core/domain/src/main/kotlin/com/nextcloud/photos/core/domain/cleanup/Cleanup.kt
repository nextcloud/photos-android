/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.cleanup

import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import java.text.Normalizer

/**
 * Candidates for "Free up space" on the server (SPEC §7.15, as iOS `Cleanup` and the web app's `cleanup.ts`).
 *
 * Everything offered here is deleted from the server, so the rules are conservative: a file is only called a
 * screenshot when its name (or, as on Android, its folder: `DCIM/Screenshots`, `Pictures/Screenshots`) says so, or when
 * it is a PNG with exactly the pixel size of a phone screen and no location. A PNG alone is never enough: scans,
 * drawings, exports and transparent graphics are PNGs too.
 */
object Cleanup {
    /** Size above which a video is suggested, in bytes (100 MiB). */
    const val LARGE_VIDEO_SIZE: Long = 100L * 1024 * 1024

    /** In the order Clean up lists them. */
    enum class Category { SCREENSHOTS, SCREEN_RECORDINGS, LARGE_VIDEOS }

    /** The candidates of one category, largest first. */
    data class Candidates(val category: Category, val items: List<MediaItem>) {
        val totalBytes: Long get() = items.sumOf { it.size }
    }

    /**
     * Names given to screenshots by common systems (EN/DE/FR/ES/NL). Separators may be a space, `_`, `-` or nothing;
     * `.{1,3}` covers the different apostrophes and decomposed accents. The same as iOS.
     */
    private val screenshotNames = listOf(
        "screen[ _-]?shot",
        "bildschirmfoto",
        "capture d.{1,3}cran",
        "captura de pantalla",
        "schermafbeelding",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    /** Names given to screen recordings, in the same form. */
    private val screenRecordingNames = listOf(
        "screen[ _-]?record",
        "screencast",
        "bildschirmaufnahme",
        "enregistrement de l.{1,3}cran",
        "grabaci.{1,2}n de pantalla",
        "schermopname",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    /** Resolutions of common phone screens, in pixels, portrait (the web app's and iOS's table). */
    private val phoneScreenSizes: Set<Pair<Int, Int>> = setOf(
        // iPhone
        640 to 1136, 750 to 1334, 828 to 1792, 1080 to 2340, 1125 to 2436, 1170 to 2532, 1179 to 2556, 1206 to 2622,
        1242 to 2208, 1242 to 2688, 1284 to 2778, 1290 to 2796, 1320 to 2868,
        // Android
        720 to 1280, 720 to 1600, 1080 to 1920, 1080 to 2160, 1080 to 2280, 1080 to 2400, 1440 to 2560, 1440 to 2960,
        1440 to 3040, 1440 to 3120, 1440 to 3200,
    )

    private const val PNG = "image/png"
    private const val DELETE_PERMISSION = 'D'

    private fun matches(name: String, patterns: List<Regex>): Boolean {
        val normalized = Normalizer.normalize(name, Normalizer.Form.NFC)
        return patterns.any { it.containsMatchIn(normalized) }
    }

    /** The name of the folder [item] is in ("Screenshots" for "/InstantUpload/Screenshots/a.png"). */
    private fun folderName(item: MediaItem): String = item.path.substringBeforeLast('/', "").substringAfterLast('/')

    /** Whether the dimensions are exactly those of a phone screen, in either orientation. */
    fun isPhoneScreenSize(width: Int, height: Int): Boolean =
        (minOf(width, height) to maxOf(width, height)) in phoneScreenSizes

    /**
     * A screenshot is an image named like one or in a folder named like one (Android's `Screenshots`), or a PNG with
     * the exact size of a phone screen that carries no location (the only camera metadata the index keeps).
     */
    fun isScreenshot(item: MediaItem): Boolean {
        if (item.kind != MediaKind.IMAGE) return false
        if (matches(item.name, screenshotNames) || matches(folderName(item), screenshotNames)) return true
        val width = item.width
        val height = item.height
        if (!item.mimeType.equals(PNG, ignoreCase = true) || item.latitude != null || item.longitude != null) {
            return false
        }
        return width != null && height != null && isPhoneScreenSize(width, height)
    }

    /** A video named like a screen recording, or in a folder named like one (Android's `Screen recordings`). */
    fun isScreenRecording(item: MediaItem): Boolean = item.kind == MediaKind.VIDEO &&
        (matches(item.name, screenRecordingNames) || matches(folderName(item), screenRecordingNames))

    fun isLargeVideo(item: MediaItem, threshold: Long = LARGE_VIDEO_SIZE): Boolean =
        item.kind == MediaKind.VIDEO && item.size > threshold

    /**
     * The category of an item, or null when it is not a candidate. Each item is in one category at most, so the sizes
     * add up: a screen recording is not listed again among the large videos.
     */
    fun category(item: MediaItem, threshold: Long = LARGE_VIDEO_SIZE): Category? = when {
        isScreenshot(item) -> Category.SCREENSHOTS
        isScreenRecording(item) -> Category.SCREEN_RECORDINGS
        isLargeVideo(item, threshold) -> Category.LARGE_VIDEOS
        else -> null
    }

    /** Whether the user may delete [item]: their own files (not others' photos in shared albums) with D. */
    fun canDelete(item: MediaItem): Boolean =
        item.isInOwnFiles && item.permissions?.contains(DELETE_PERMISSION) != false

    /**
     * Non-empty categories in a fixed order, each sorted largest first. Items the user may not delete and Live Photo
     * videos (they belong to their still) are left out; archived items are never passed in.
     */
    fun candidates(items: List<MediaItem>, threshold: Long = LARGE_VIDEO_SIZE): List<Candidates> {
        val buckets = items.asSequence()
            .filter { canDelete(it) && !it.isLivePhotoVideo }
            .mapNotNull { item -> category(item, threshold)?.let { it to item } }
            .groupBy({ it.first }, { it.second })
        return Category.entries.mapNotNull { category ->
            val members = buckets[category].orEmpty()
            if (members.isEmpty()) {
                null
            } else {
                Candidates(
                    category,
                    members.sortedWith(
                        compareByDescending<MediaItem> {
                            it.size
                        }.thenBy { it.fileId },
                    ),
                )
            }
        }
    }
}
