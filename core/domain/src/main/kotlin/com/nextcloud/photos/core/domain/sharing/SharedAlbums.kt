/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.sharing

/** Albums other users shared with the user (SPEC §7.6 SH-3, as iOS). */
object SharedAlbums {
    private val OWNER_SUFFIX = Regex("""^(.+) \([^()]+\)$""")

    /**
     * The title to show: the server names a shared album `"<title> (<owner>)"` (photos-server-api.md §7.2), also in
     * `nc:original-name`, so the owner's id is taken off, as the web app does.
     */
    fun title(name: String, ownerId: String?): String {
        val suffix = ownerId?.let { " ($it)" }
        return when {
            suffix != null && name.endsWith(suffix) && name.length > suffix.length -> name.removeSuffix(suffix)
            else -> OWNER_SUFFIX.matchEntire(name)?.groupValues?.get(1) ?: name
        }
    }
}
