/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.albums

/** Why a name can't be an album's name. */
enum class AlbumNameError { EMPTY, INVALID, EXISTS }

/** Album names are path segments on the server: not blank, no slashes, unique among the user's albums. */
fun albumNameError(name: String, others: List<String>): AlbumNameError? {
    val trimmed = name.trim()
    return when {
        trimmed.isEmpty() -> AlbumNameError.EMPTY
        trimmed.any { it == '/' || it == '\\' } -> AlbumNameError.INVALID
        trimmed in others -> AlbumNameError.EXISTS
        else -> null
    }
}
