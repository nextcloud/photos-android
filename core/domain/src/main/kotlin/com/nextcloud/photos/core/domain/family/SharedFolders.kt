/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.family

import com.nextcloud.photos.core.model.SharedFolder
import java.text.Collator

/** A folder at the top level of the user's files, as a PROPFIND describes it. */
data class TopLevelFolder(
    val path: String,
    /** `oc:permissions`, for example "RGDNVCK". */
    val permissions: String = "",
    /** `nc:mount-type`: empty for own storage, "shared" for a received share, "group" for a group folder. */
    val mountType: String = "",
    /** `oc:share-types`: how the user shares it (0 user, 1 group, 3 link, 4 email, 6 federated, 7 Team…). */
    val shareTypes: List<Int> = emptyList(),
    val ownerDisplayName: String = "",
)

/** A folder share as the sharing API lists it (received or the user's own). */
data class FolderShare(
    /** Where the folder is in the user's files ("/Shared/Kids"). */
    val path: String,
    val isFolder: Boolean,
    /** The share's type (as [TopLevelFolder.shareTypes]). */
    val shareType: Int,
    /** The OCS permission bits (1 read, 2 update, 4 create, 8 delete, 16 share). */
    val permissions: Int = 0,
    val ownerDisplayName: String = "",
    val shareWith: String = "",
    val shareWithDisplayName: String = "",
)

/**
 * Folders shared with or by the user that the user can add files to (SPEC §8, as iOS §16.7.2
 * `PhotosAPI.sharedFolders`):
 * the top level of the user's files (where received shares and group folders appear by default), received folder
 * shares wherever they were moved, and the user's own folders shared with people, groups or Teams. Public links alone
 * don't make a family folder.
 */
object SharedFolders {
    const val SHARE_USER = 0
    const val SHARE_GROUP = 1
    const val SHARE_LINK = 3
    const val SHARE_EMAIL = 4
    const val SHARE_FEDERATED = 6
    const val SHARE_TEAM = 7
    const val SHARE_FEDERATED_GROUP = 9

    /** The OCS permission to create files in a folder. */
    const val PERMISSION_CREATE = 4

    private val recipients = setOf(SHARE_USER, SHARE_GROUP, SHARE_TEAM, SHARE_FEDERATED, SHARE_FEDERATED_GROUP)
    private val receivedMounts = setOf("shared", "shared-root", "federated", "federated-shared")
    private const val GROUP_MOUNT = "group"

    /** Combines what the listings say, one entry per folder, by path, sorted by name as people sort. */
    fun combine(root: List<TopLevelFolder>, received: List<FolderShare>, own: List<FolderShare>): List<SharedFolder> {
        val byPath = LinkedHashMap<String, SharedFolder>()
        root.forEach { folder -> topLevel(folder)?.let { byPath[it.path] = it } }
        received.filter { it.isFolder && it.permissions and PERMISSION_CREATE != 0 }.forEach { share ->
            normalized(share.path)?.let { path ->
                val folder = byPath[path] ?: SharedFolder(path, SharedFolder.Kind.RECEIVED)
                byPath[path] = folder.ownedBy(share.ownerDisplayName)
            }
        }
        own.filter { it.isFolder && it.shareType in recipients }.forEach { share ->
            normalized(share.path)?.let { path ->
                val folder = byPath[path] ?: SharedFolder(path, SharedFolder.Kind.OWN)
                if (folder.kind == SharedFolder.Kind.OWN) byPath[path] = folder.sharedWith(share)
            }
        }
        val collator = Collator.getInstance().apply { strength = Collator.SECONDARY }
        return byPath.values.sortedWith { a, b -> collator.compare(a.name, b.name) }
    }

    /** A folder at the top level that can be a family folder, or null (hidden, read-only, own and not shared). */
    private fun topLevel(folder: TopLevelFolder): SharedFolder? {
        val path = normalized(folder.path) ?: return null
        val writable = 'C' in folder.permissions || 'K' in folder.permissions
        if (path.substringAfterLast('/').startsWith(".") || !writable) return null
        return when (folder.mountType) {
            GROUP_MOUNT -> SharedFolder(path, SharedFolder.Kind.GROUP_FOLDER)

            in receivedMounts -> SharedFolder(path, SharedFolder.Kind.RECEIVED, folder.ownerDisplayName)

            // Own folder: only when it is shared with someone (a link alone is no family folder).
            else -> SharedFolder(path, SharedFolder.Kind.OWN).takeIf {
                folder.shareTypes.any { it != SHARE_LINK && it != SHARE_EMAIL }
            }
        }
    }

    private fun SharedFolder.ownedBy(owner: String) =
        if (ownerDisplayName.isEmpty()) copy(ownerDisplayName = owner) else this

    private fun SharedFolder.sharedWith(share: FolderShare): SharedFolder {
        val name = share.shareWithDisplayName.ifEmpty { share.shareWith }
        return if (name.isNotEmpty() && name !in sharedWith) copy(sharedWith = sharedWith + name) else this
    }

    /** "/Family/" → "/Family"; null for the root or nothing. */
    private fun normalized(path: String): String? {
        val trimmed = path.trimEnd('/')
        if (trimmed.isEmpty()) return null
        return if (trimmed.startsWith("/")) trimmed else "/$trimmed"
    }
}
