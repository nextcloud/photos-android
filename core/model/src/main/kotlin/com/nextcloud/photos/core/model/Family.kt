/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import kotlinx.serialization.Serializable

/**
 * A folder the user shares with others or that others share with the user, and that the user can add files to: where
 * a family library can live (SPEC §8, as iOS §16.7.2 `SharedFolder`). Found with Nextcloud's normal WebDAV and sharing
 * APIs; nothing is created.
 *
 * @param path below the user's files root, for example "/Family"
 * @param ownerDisplayName who owns it (received shares); empty for the user's own and group folders
 * @param sharedWith who it is shared with (own folders), as far as the server lists it
 */
@Serializable
data class SharedFolder(
    val path: String,
    val kind: Kind = Kind.OWN,
    val ownerDisplayName: String = "",
    val sharedWith: List<String> = emptyList(),
) {
    val name: String get() = path.trimEnd('/').substringAfterLast('/')

    @Serializable
    enum class Kind {
        /** Someone shared it with the user (directly, through a group or a Team). */
        RECEIVED,

        /** A group folder (Team folder) of the admin's. */
        GROUP_FOLDER,

        /** The user's own folder, shared with people or groups. */
        OWN,
    }
}

/**
 * The family library's options (as iOS `FamilyLibrarySettings`), kept per account on this device.
 *
 * @param folder the shared folder the family's photos go into; null while it is not set up
 * @param members the family members: named people of Recognize
 * @param copies copy instead of move: the photos stay in the user's own folders too
 */
@Serializable
data class FamilyLibrarySettings(
    val folder: SharedFolder? = null,
    val members: List<String> = emptyList(),
    val copies: Boolean = false,
) {
    val isSetUp: Boolean get() = folder != null
}

/** What the user did with a suggested photo; such a photo is never suggested again (as iOS `FamilyStore.Decision`). */
enum class FamilyDecision(val raw: String) {
    MOVED("moved"),
    COPIED("copied"),
    DISMISSED("dismissed"),
    ;

    companion object {
        fun of(raw: String): FamilyDecision? = entries.firstOrNull { it.raw == raw }
    }
}
