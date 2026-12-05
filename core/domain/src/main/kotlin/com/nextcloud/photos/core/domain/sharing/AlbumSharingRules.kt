/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.sharing

import com.nextcloud.photos.core.model.AlbumCollaborator

/** Whether an album can get a public link, and why not (SPEC §7.6 SH-2, §5.1 managed configuration). */
enum class PublicLinkAvailability {
    AVAILABLE,

    /** The device's management turned external sharing off (`disableExternalSharing`). */
    TURNED_OFF_BY_ORGANIZATION,

    /** The server does not allow public links (`files_sharing.public.enabled`). */
    TURNED_OFF_ON_SERVER,

    /**
     * The server requires a password or an expiry date for public links. Album links of the Photos app can have
     * neither, so offering one would get around the server's rule.
     */
    PROTECTION_REQUIRED,
}

/** Rules of album sharing (SH-1, SH-2), as photos-apple `SharingAPI` and `SessionModel+Albums`. */
object AlbumSharingRules {
    private const val PUBLIC_ALBUM_PATH = "/index.php/apps/photos/public/"
    private const val HTTP = "http://"

    /**
     * The list to send when the user changed [base] (what the sheet showed) into [desired], while the server has
     * [current] now: only what the user added or removed is applied to [current], so a collaborator someone added
     * elsewhere meanwhile is kept. Collaborators match by type and id; the one public link matches by type.
     */
    fun merge(
        base: List<AlbumCollaborator>,
        desired: List<AlbumCollaborator>,
        current: List<AlbumCollaborator>,
    ): List<AlbumCollaborator> {
        val baseKeys = base.map { it.key }.toSet()
        val desiredKeys = desired.map { it.key }.toSet()
        val currentKeys = current.map { it.key }.toSet()
        val removed = baseKeys - desiredKeys
        return current.filterNot { it.key in removed } +
            desired.filter { it.key !in baseKeys && it.key !in currentKeys }
    }

    /** The link people open in a browser: `<server>/index.php/apps/photos/public/<token>`. */
    fun publicAlbumUrl(serverUrl: String, token: String): String = serverUrl.trimEnd('/') + PUBLIC_ALBUM_PATH + token

    /** A link on a server without TLS can be read on the way; the sheet says so. */
    fun isUnencrypted(serverUrl: String): Boolean = serverUrl.startsWith(HTTP, ignoreCase = true)

    fun publicLinkAvailability(
        externalSharingDisabled: Boolean,
        publicLinksEnabled: Boolean,
        passwordEnforced: Boolean,
        expiryEnforced: Boolean,
    ): PublicLinkAvailability = when {
        externalSharingDisabled -> PublicLinkAvailability.TURNED_OFF_BY_ORGANIZATION
        !publicLinksEnabled -> PublicLinkAvailability.TURNED_OFF_ON_SERVER
        passwordEnforced || expiryEnforced -> PublicLinkAvailability.PROTECTION_REQUIRED
        else -> PublicLinkAvailability.AVAILABLE
    }
}
