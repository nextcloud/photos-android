/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import kotlinx.serialization.Serializable

/**
 * What the server of an account supports (SPEC §5.2, as iOS §5.3). Features that need something missing here are
 * hidden, not disabled. Stored per account as JSON; unknown fields are ignored when reading, so adding a flag is safe.
 */
@Serializable
data class ServerFeatures(
    /** For example "33.0.11". */
    val serverVersion: String,
    /** Primary colour of the server theme ("#0082c9"), null when theming is off. */
    val themeColor: String? = null,
    val trashbin: Boolean = false,
    val notifications: Boolean = false,
    val publicLinks: Boolean = false,
    /**
     * Sharing is on (`files_sharing.api_enabled`). True when unknown, as for features stored before it was detected:
     * the server refuses what it does not allow anyway.
     */
    val sharing: Boolean = true,
    /** Public links need a password (`files_sharing.public.password.enforced`). */
    val publicLinkPasswordEnforced: Boolean = false,
    /** Public links need an expiry date (`files_sharing.public.expire_date.enforced`). */
    val publicLinkExpiryEnforced: Boolean = false,
    /** The Photos WebDAV root (albums, places) answers. */
    val photosDav: Boolean = false,
    val places: Boolean = false,
    val recognize: Boolean = false,
    val systemTags: Boolean = false,
    /** Companion API: day counts for the timeline scrubber. */
    val timelineDays: Boolean = false,
    /** Unified search knows Photos albums. */
    val unifiedSearchPhotos: Boolean = false,
    /** Task processing types (text2text, OCR, image analysis). */
    val taskTypes: Set<String> = emptySet(),
    /** Where the Photos settings came from. */
    val configSource: ConfigSource = ConfigSource.DEFAULTS,
    val photos: PhotosConfig = PhotosConfig(),
    /** ETag of the capabilities response, to notice changes. */
    val capabilitiesEtag: String? = null,
    /** Names the server forbids, for Files-compatible backup paths (SPEC §7.18.2). */
    val filenameRules: FilenameRules = FilenameRules(),
) {
    val version: ServerVersion? get() = ServerVersion.parse(serverVersion)

    enum class ConfigSource { CONFIG_API, INITIAL_STATE, DEFAULTS }
}

/** The user's Photos settings and the server's lists, as the web app knows them. */
@Serializable
data class PhotosConfig(
    val sourceFolders: List<String> = listOf(DEFAULT_FOLDER),
    val uploadFolder: String = DEFAULT_FOLDER,
    val imageMimes: List<String> = DEFAULT_IMAGE_MIMES,
    val videoMimes: List<String> = DEFAULT_VIDEO_MIMES,
    val nomediaPaths: List<String> = emptyList(),
    val croppedLayout: Boolean = false,
    val recognizeEnabled: Boolean = false,
    val mapsEnabled: Boolean = false,
    val systemTagsEnabled: Boolean = false,
) {
    companion object {
        const val DEFAULT_FOLDER = "/Photos"
        val DEFAULT_IMAGE_MIMES =
            listOf("image/jpeg", "image/png", "image/heic", "image/heif", "image/webp", "image/avif")
        val DEFAULT_VIDEO_MIMES = listOf("video/mp4", "video/quicktime")
    }
}
