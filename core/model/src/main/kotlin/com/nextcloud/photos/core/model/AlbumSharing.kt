/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * A user, group or the public link an own album is shared with (SPEC §7.6 SH-1, SH-2; the server's
 * `nc:collaborators`).
 *
 * @param id user or group id; for [Type.LINK] the link's token, empty until the server made one
 * @param label display name of the user or group
 */
data class AlbumCollaborator(val id: String, val label: String, val type: Type) {
    enum class Type { USER, GROUP, LINK }

    /** Two entries are the same collaborator when type and id match; an album has at most one link. */
    val key: String get() = if (type == Type.LINK) LINK_KEY else "${type.name}:$id"

    companion object {
        private const val LINK_KEY = "link"

        /** What asks the server for a new public link. */
        fun newLink(label: String = "Public link") = AlbumCollaborator(id = "", label = label, type = Type.LINK)
    }
}

/** Who an own album is shared with, as the server has it now. */
data class AlbumSharing(val collaborators: List<AlbumCollaborator>) {
    /** Users and groups, in the server's order. */
    val people: List<AlbumCollaborator> get() = collaborators.filter { it.type != AlbumCollaborator.Type.LINK }

    /** The public link's token, null without a link. */
    val linkToken: String? get() = collaborators.firstOrNull { it.type == AlbumCollaborator.Type.LINK }?.id
        ?.takeIf { it.isNotEmpty() }

    val isShared: Boolean get() = collaborators.isNotEmpty()
}
