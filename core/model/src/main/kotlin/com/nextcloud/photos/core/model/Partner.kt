/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import kotlinx.serialization.Serializable

/**
 * A folder someone shared with the user whose photos appear in the user's library ("partner sharing", SH-8, as iOS
 * `PartnerFolder`). Built from Nextcloud's normal sharing only: nothing changes on the server, not even the Photos
 * app's timeline folders.
 *
 * @property path where the received share is in the user's files (`/Anna's photos`)
 */
@Serializable
data class PartnerFolder(val path: String, val ownerId: String, val ownerDisplayName: String)

/**
 * The partner folders of an account and whether their photos are shown (as iOS `PartnerSettings`); on this device.
 *
 * @property showInLibrary off hides partner photos in the Library; they stay indexed, so turning it on is instant
 */
@Serializable
data class PartnerSettings(val folders: List<PartnerFolder> = emptyList(), val showInLibrary: Boolean = true) {
    /** The partner folder that holds a file or folder path. */
    fun partner(containing: String): PartnerFolder? = folders.firstOrNull { PartnerPaths.isBelow(containing, it.path) }
}

/** A share another user or a group made with the user, as the server lists it (`shared_with_me`). */
data class ReceivedShare(
    /** Where it is in the user's files. */
    val path: String,
    val isFolder: Boolean,
    /** The OCS share type: 0 user, 1 group, 3 link, 6 federated, 7 Team… */
    val shareType: Int,
    val ownerId: String,
    val ownerDisplayName: String,
)

object PartnerPaths {
    /** [path] is [folder] itself or inside it. */
    fun isBelow(path: String, folder: String): Boolean {
        if (folder == "/") return true
        val trimmed = folder.trimEnd('/')
        return path == trimmed || path.startsWith("$trimmed/")
    }
}
