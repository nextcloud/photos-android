/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/** A public album as anyone with its link sees it (SH-6): read without an account, nothing is stored. */
data class PublicAlbum(
    val title: String,
    val description: String? = null,
    val location: String? = null,
    val photos: List<PublicPhoto> = emptyList(),
)

/**
 * A photo or video of a [PublicAlbum].
 *
 * @property childName the name in the album, `<fileId>-<name>`, under which the original is read
 * @property captureTime unix seconds: the photo's original date, else its last change
 */
data class PublicPhoto(
    val fileId: Long,
    val childName: String,
    val name: String,
    val mimeType: String,
    val captureTime: Long,
    val width: Int? = null,
    val height: Int? = null,
    val blurhash: String? = null,
) {
    val isVideo: Boolean get() = mimeType.startsWith("video/")
}
