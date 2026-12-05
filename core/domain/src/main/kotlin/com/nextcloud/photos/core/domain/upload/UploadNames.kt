/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.upload

/**
 * File names for manual uploads (SPEC §7.17, as iOS): the original name, and on a name collision " (2)", " (3)", …
 * before the extension. A manual upload never overwrites.
 */
object UploadNames {
    /** Characters Nextcloud does not allow in names; replaced with "_" (as the Files app's AutoRename). */
    private val forbidden = Regex("""[/\\:*?"<>|\u0000-\u001F]""")

    /** Name used when the source has none. */
    const val FALLBACK = "upload"

    /** A name the server accepts: without path separators or control characters, not empty, not hidden. */
    fun sanitize(name: String): String {
        val cleaned = name.replace(forbidden, "_").trim().trimStart('.').trimEnd('.', ' ')
        return cleaned.ifEmpty { FALLBACK }
    }

    /** [name] for attempt [attempt] (1 = as it is): "IMG_1.jpg", "IMG_1 (2).jpg", "IMG_1 (3).jpg", … */
    fun candidate(name: String, attempt: Int): String {
        require(attempt >= 1) { "Attempts start at 1" }
        if (attempt == 1) return name
        val dot = name.lastIndexOf('.')
        return if (dot > 0) {
            "${name.substring(0, dot)} ($attempt)${name.substring(dot)}"
        } else {
            "$name ($attempt)"
        }
    }

    /** Path of [name] in [folder] ("/" is the files root). */
    fun path(folder: String, name: String): String = folder.trimEnd('/') + "/" + name

    /** [folder] as a clean absolute path: "/Photos/2026" (no trailing slash; "/" for the root). */
    fun normalizeFolder(folder: String): String {
        val parts = folder.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }
        return "/" + parts.joinToString("/")
    }
}
