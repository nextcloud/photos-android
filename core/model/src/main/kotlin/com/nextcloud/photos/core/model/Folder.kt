/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/** The user's own folders, or the folders others share with them (SPEC §7.11, FS-1, FS-2). */
enum class FolderView { FOLDERS, SHARED }

/** A photo of a folder's mosaic. */
data class FolderPreview(val fileId: Long, val etag: String)

/** A folder of the Folders or "Shared with you" view that holds photos or videos (FS-1, FS-2). */
data class Folder(
    val view: FolderView,
    /** Below the user's files root, for example "/Photos/2025"; "/" for the root of the view. */
    val path: String,
    val name: String,
    val fileId: Long? = null,
    val etag: String? = null,
    /** `nc:mount-type`: null for own storage, "shared" for a received share, "group" for a group folder. */
    val mountType: String? = null,
    val ownerId: String? = null,
    /** Who shared it with the user, as the server names them. */
    val ownerName: String? = null,
    /** WebDAV permissions (`oc:permissions`), for example "RGDNVCK". */
    val permissions: String? = null,
    /** Up to four photos for its mosaic; empty until read. */
    val previews: List<FolderPreview> = emptyList(),
    /** Its content was read before, so it can be shown offline. */
    val contentFetched: Boolean = false,
) {
    val isRoot: Boolean get() = path == FolderPaths.ROOT

    /** A received share or a group folder. */
    val isSharedWithUser: Boolean get() = mountType == MOUNT_SHARED || mountType == MOUNT_GROUP

    val isGroupFolder: Boolean get() = mountType == MOUNT_GROUP

    /** New files can be put into it (`C`, create files); unknown permissions count as yes, the server decides. */
    val canUpload: Boolean get() = permissions?.contains(PERMISSION_CREATE) ?: true

    /** Whoever may share it can open "Share via Nextcloud" (`R`, reshare; own folders always). */
    val canShare: Boolean get() = !isRoot && (!isSharedWithUser || permissions?.contains(PERMISSION_SHARE) != false)

    internal companion object {
        const val MOUNT_SHARED = "shared"
        const val MOUNT_GROUP = "group"
        private const val PERMISSION_CREATE = 'C'
        private const val PERMISSION_SHARE = 'R'
    }
}

/**
 * Where "Show in folder" (FS-3) opens for a photo: the folder holding it, in the view that lists it — "Shared with
 * you" for files of a received share or a group folder, else Folders.
 */
data class FolderLocation(val view: FolderView, val path: String) {
    companion object {
        /**
         * The folder of [item]; null where it has none to show: others' photos in a shared album (not in the user's
         * files, SH-3) and archived photos (their folder is the hidden archive, SPEC §7.13).
         */
        fun of(item: MediaItem): FolderLocation? {
            if (!item.isInOwnFiles || ArchivePaths.isArchived(item.path)) return null
            val parent = FolderPaths.parent(item.path) ?: return null
            val shared = item.mountType == Folder.MOUNT_SHARED || item.mountType == Folder.MOUNT_GROUP
            return FolderLocation(if (shared) FolderView.SHARED else FolderView.FOLDERS, parent)
        }
    }
}

/** Paths of the Folders and "Shared with you" views. */
object FolderPaths {
    const val ROOT = "/"

    /** "/Photos/2025/" → "/Photos/2025"; "" → "/". */
    fun normalize(path: String): String = "/" + path.trim('/')

    /** The folder holding [path]; null for the root. */
    fun parent(path: String): String? {
        val normalized = normalize(path)
        if (normalized == ROOT) return null
        return normalize(normalized.substringBeforeLast('/'))
    }

    /** The last part of [path]; empty for the root. */
    fun name(path: String): String = normalize(path).substringAfterLast('/')

    /**
     * The folders from [root] down to [path], for a breadcrumb: "/Photos/2025" → ["/", "/Photos", "/Photos/2025"]. A
     * [path] outside [root] starts at itself.
     */
    fun trail(path: String, root: String = ROOT): List<String> {
        val target = normalize(path)
        val start = normalize(root)
        if (start != ROOT && target != start && !target.startsWith("$start/")) return listOf(target)
        val trail = mutableListOf<String>()
        var current: String? = target
        while (current != null) {
            trail.add(0, current)
            if (current == start) break
            current = parent(current)
        }
        return trail
    }
}
