/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.albums

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.domain.sharing.AlbumSharingRules
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.model.AlbumSharing
import com.nextcloud.photos.core.network.AlbumService
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Who an own album is shared with (SPEC §7.6 SH-1, SH-2). Unlike the album's other changes this is not queued: the
 * server makes the link's token and checks the users and groups, so sharing needs a connection, as on iOS.
 */
@Singleton
class AlbumSharingRepository @Inject constructor(
    private val databases: LibraryDatabases,
    private val credentials: AccountCredentialsProvider,
    private val service: AlbumService,
    private val albums: AlbumRepository,
) {
    /**
     * The album's name on the server, or null while the server does not have it as it shows here (a queued create,
     * rename or delete): then it cannot be shared yet.
     */
    suspend fun remoteName(account: AccountId, albumId: Long): String? = databases.get(account).albumDao().get(albumId)
        ?.takeIf { !it.deleted && it.remoteName != null && it.remoteName == it.name }
        ?.remoteName

    suspend fun load(account: Account, albumId: Long): AlbumSharing {
        val name = requireRemote(account.id, albumId)
        return AlbumSharing(service.album(credentials.credentials(account), name).collaborators)
            .also { albums.rememberSharing(account.id, name, it) }
    }

    /**
     * Changes what the user saw ([base]) into [desired]: the album is read again right before writing and only the
     * difference is applied to what the server has now. Returns the album's sharing as the server has it afterwards,
     * with the token of a new link.
     */
    suspend fun update(
        account: Account,
        albumId: Long,
        base: List<AlbumCollaborator>,
        desired: List<AlbumCollaborator>,
    ): AlbumSharing {
        val name = requireRemote(account.id, albumId)
        val client = credentials.credentials(account)
        val current = service.album(client, name).collaborators
        service.setCollaborators(client, name, AlbumSharingRules.merge(base, desired, current))
        return AlbumSharing(service.album(client, name).collaborators)
            .also { albums.rememberSharing(account.id, name, it) }
    }

    suspend fun search(account: Account, query: String): List<AlbumCollaborator> =
        service.searchSharees(credentials.credentials(account), query)

    private suspend fun requireRemote(account: AccountId, albumId: Long): String =
        checkNotNull(remoteName(account, albumId)) { "Album $albumId is not on the server yet" }
}
