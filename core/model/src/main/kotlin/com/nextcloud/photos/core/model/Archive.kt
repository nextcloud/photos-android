/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * The archive (SPEC §7.13, as iOS §7.13 and the web app's `archive.ts`): an archived file is moved to
 * `/.archive/<original path>`, and unarchiving moves it back. This convention is shared with the web app and the iOS
 * app, so all of them agree on what is archived.
 */
object ArchivePaths {
    /** The archive folder below the user's files root; it lies outside the timeline folders. */
    const val ROOT = "/.archive"

    /** Whether [path] (below the user's files root) is in the archive. */
    fun isArchived(path: String): Boolean = path.startsWith("$ROOT/")

    /** Where [path] goes when it is archived: "/Photos/a.jpg" → "/.archive/Photos/a.jpg". */
    fun archived(path: String): String = if (isArchived(path)) path else ROOT + "/" + path.trimStart('/')

    /** Where an archived [path] goes back to: "/.archive/Photos/a.jpg" → "/Photos/a.jpg". */
    fun original(path: String): String = if (isArchived(path)) path.removePrefix(ROOT) else path

    /**
     * Whether the user can archive or unarchive [item]: only their own files (not shared with them, `nc:mount-type`
     * empty, owned by [userId]) that they may delete (`oc:permissions` with D), as the web app allows.
     */
    fun canMove(item: MediaItem, userId: String): Boolean = item.isInOwnFiles &&
        item.mountType.isNullOrEmpty() &&
        (item.ownerId == null || item.ownerId == userId) &&
        item.permissions?.contains(DELETE_PERMISSION) != false

    private const val DELETE_PERMISSION = 'D'
}

/**
 * A photo or video in the server's trash bin (SPEC §7.14, as iOS `TrashedItem`). Times are epoch seconds.
 *
 * @param trashName its name in the trash bin, e.g. "IMG_1.jpg.d1700000000"
 * @param originalLocation where it was, below the user's files root without the leading slash, e.g. "Photos/IMG_1.jpg"
 */
data class TrashedItem(
    val trashName: String,
    val fileId: Long,
    val originalName: String,
    val originalLocation: String,
    val deletedAt: Long?,
    val mimeType: String,
    val size: Long,
    val hasPreview: Boolean = true,
) {
    val kind: MediaKind get() = if (mimeType.startsWith("video/")) MediaKind.VIDEO else MediaKind.IMAGE

    /** The folder it was in, without the leading slash; empty for the top folder. */
    val originalFolder: String get() = originalLocation.substringBeforeLast('/', "")
}
