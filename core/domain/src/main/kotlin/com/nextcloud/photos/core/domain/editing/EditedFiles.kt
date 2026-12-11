/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

/**
 * The rules of writing an edit into a file (SPEC §7.16, as iOS `PhotoEditSaving` and `FileVersions`,
 * docs/EDIT-FORMAT.md §6): which originals can be replaced, how the original is named among the file's versions, and
 * the name of a copy.
 */
object EditedFiles {
    /** The name the original gets among the file's versions; found again by it on every device, in every language. */
    const val ORIGINAL_LABEL = "Original (Nextcloud Photos)"

    /** This app writes JPEG: only JPEG originals are replaced in their own format; others are saved as a copy. */
    private val REWRITABLE = setOf("jpg", "jpeg")

    /** A version name the apps gave: [ORIGINAL_LABEL], or `ORIGINAL_LABEL: <the user's own name>`. */
    fun isOriginal(label: String?): Boolean = label == ORIGINAL_LABEL || label?.startsWith("$ORIGINAL_LABEL: ") == true

    /** The name for the current version, keeping a name the user gave it inside ours. */
    fun originalLabel(current: String?): String = current?.let { "$ORIGINAL_LABEL: $it" } ?: ORIGINAL_LABEL

    /** The original [name] can be replaced by the edited picture (written as JPEG). */
    fun canRewrite(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in REWRITABLE

    /**
     * The name of a copy of [name] (as iOS: `<name> (edited).jpg`); the [attempt]th when that one is taken
     * (`<name> (edited 2).jpg`).
     */
    fun copyName(name: String, attempt: Int = 1): String {
        val base = name.substringBeforeLast('.').ifEmpty { name }
        val suffix = if (attempt <= 1) "edited" else "edited $attempt"
        return "$base ($suffix).jpg"
    }

    /** Nextcloud's permission letter of a file the user may change. */
    private const val WRITE = 'W'

    /** The file's WebDAV permissions (`oc:permissions`) allow writing it; unknown permissions are own files. */
    fun canWrite(permissions: String?): Boolean = permissions == null || WRITE in permissions

    /**
     * Where Save as Copy puts the copy of the photo at [path], in order: next to it when it is in the user's files
     * ([inOwnFiles]), then the user's own [uploadFolder] (a photo of an album shared with the user, or a share the
     * user may not add files to).
     */
    fun copyFolders(path: String, inOwnFiles: Boolean, uploadFolder: String): List<String> {
        val next = path.substringBeforeLast('/', "").takeIf { inOwnFiles }
        return listOfNotNull(next, uploadFolder.trimEnd('/')).distinct()
    }
}
