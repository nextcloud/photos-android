/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What the phone app sends to the Wear OS app (SPEC §10, as iOS §15.3 `WatchDigest`): today's photos as small JPEGs
 * and this description of them. The watch never signs in to the server; it shows what the phone sent last (Wearable
 * Data Layer, gplay only).
 */
@Serializable
data class WatchDigest(
    /** The day this digest is for: the phone's day, as days since 1970-01-01. */
    val day: Long,
    /** "3 years ago" or the memory's title: the heading of [Section.ON_THIS_DAY]. */
    val onThisDayTitle: String? = null,
    val photos: List<Photo> = emptyList(),
    /** The photo of the day for the tile and the complication (one of [photos]). */
    val photoOfTheDay: Long? = null,
    /** App lock is on on the phone: the watch shows nothing of the library. */
    val locked: Boolean = false,
    /** No account on the phone: the watch asks to open the app there. */
    val signedOut: Boolean = false,
) {
    @Serializable
    enum class Section {
        /** From this day in earlier years (or the newest memory when there are none today). */
        ON_THIS_DAY,
        FAVORITES,
    }

    @Serializable
    data class Photo(
        val id: Long,
        val section: Section,
        /** When it was taken (epoch seconds). */
        val captureTime: Long,
        /** UTC offset of the place it was taken, in seconds, when the camera wrote one (TL-2). */
        val offset: Int? = null,
        val place: String? = null,
        val favorite: Boolean = false,
        /** The JPEG's name ([fileName]): unique per file id and ETag, so a changed photo is sent again. */
        val file: String,
    )

    fun photos(section: Section): List<Photo> = photos.filter { it.section == section }

    val photoOfTheDayEntry: Photo? get() = photos.firstOrNull { it.id == photoOfTheDay }

    /** The files a watch must have for this digest. */
    val files: Set<String> get() = photos.mapTo(LinkedHashSet()) { it.file }

    fun encode(): String = JSON.encodeToString(serializer(), this)

    companion object {
        /** The Data Layer path of the digest's data item. */
        const val PATH = "/nextcloud-photos/watch-digest"

        /** Data map key of the encoded digest. */
        const val DIGEST_KEY = "digest"

        /** Data map key prefix of a photo's asset; the file name follows. */
        const val ASSET_PREFIX = "photo:"

        /** The capability the watch app declares (res/values/wear.xml), so the phone sends only when one has it. */
        const val CAPABILITY = "nextcloud_photos_watch"

        /** The longest edge of the JPEGs, in pixels (as iOS). */
        const val PHOTO_PIXELS = 480

        private const val MAX_NAME = 64
        private const val MAX_ETAG = 32
        private const val SUFFIX = ".jpg"

        private val JSON = Json { ignoreUnknownKeys = true }

        fun decode(text: String): WatchDigest? = runCatching { JSON.decodeFromString(serializer(), text) }.getOrNull()

        /** The JPEG's file name of a photo version. */
        fun fileName(fileId: Long, etag: String): String =
            "$fileId-${etag.filter { it.isAsciiLetterOrDigit() }.take(MAX_ETAG)}$SUFFIX"

        /**
         * A file name as [fileName] makes them. The watch stores only files with such names: what arrives is never a
         * path that leads out of its folder.
         */
        fun isValidFileName(name: String): Boolean = name.endsWith(SUFFIX) &&
            name.length <= MAX_NAME &&
            !name.startsWith(".") &&
            name.all { it.isAsciiLetterOrDigit() || it == '-' || it == '.' } &&
            !name.contains("..")

        private fun Char.isAsciiLetterOrDigit() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'
    }
}
