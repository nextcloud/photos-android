/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.tags

import com.nextcloud.android.lib.resources.photos.model.PhotoPropertySet
import com.nextcloud.android.lib.resources.systemtags.AssignSystemTagRemoteOperation
import com.nextcloud.android.lib.resources.systemtags.CreateSystemTagRemoteOperation
import com.nextcloud.android.lib.resources.systemtags.ReadFileSystemTagsRemoteOperation
import com.nextcloud.android.lib.resources.systemtags.ReadSystemTagFilesRemoteOperation
import com.nextcloud.android.lib.resources.systemtags.ReadSystemTagsInUseRemoteOperation
import com.nextcloud.android.lib.resources.systemtags.ReadSystemTagsRemoteOperation
import com.nextcloud.android.lib.resources.systemtags.SystemTag
import com.nextcloud.android.lib.resources.systemtags.UnassignSystemTagRemoteOperation
import com.nextcloud.common.NextcloudClient
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.dataOrThrow
import com.nextcloud.photos.core.network.index.RemotePhoto
import com.nextcloud.photos.core.network.index.toRemotePhoto
import com.nextcloud.photos.core.network.toNetworkException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** A system tag as the server shows it to the user (SPEC §7.10). */
data class RemoteTag(
    val id: Long,
    val name: String,
    val userVisible: Boolean = true,
    val userAssignable: Boolean = true,
    val canAssign: Boolean = true,
    val color: String? = null,
    /** On how many of the user's images it is; only in [TagService.inUse]. */
    val count: Int? = null,
    /** One of them, for a cover; only in [TagService.inUse]. */
    val coverFileId: Long? = null,
)

/**
 * Nextcloud's collaborative system tags (SPEC §7.10, as iOS `PhotosAPI` tags; photos-apple `photos-server-api.md` §15),
 * shared with Files and the web.
 */
interface TagService {
    /** The tags on the user's images with their counts and a cover (the Photos web app's Tags view). */
    suspend fun inUse(credentials: ClientCredentials): List<RemoteTag>

    /** Every tag the user can see, for the tag picker. */
    suspend fun all(credentials: ClientCredentials): List<RemoteTag>

    /** The tags of one file. */
    suspend fun tagsOf(credentials: ClientCredentials, fileId: Long): List<RemoteTag>

    /** The user's files with the tag, in any folder and of any type, with what a photo grid needs. */
    suspend fun files(credentials: ClientCredentials, tagId: Long): List<RemotePhoto>

    /** The ids of the user's files with the tag; cheaper than [files]. */
    suspend fun fileIds(credentials: ClientCredentials, tagId: Long): Set<Long>

    /** Gives the file the tag; a file that has it already counts as done. 403 when the user may not. */
    suspend fun assign(credentials: ClientCredentials, fileId: Long, tagId: Long)

    /** Takes the tag from the file; a file without it counts as done. 403 when the user may not. */
    suspend fun unassign(credentials: ClientCredentials, fileId: Long, tagId: Long)

    /**
     * Creates a tag users can give; when the name is taken (in any case, 409), the existing tag of that name is
     * returned instead (as iOS `createTag`).
     */
    suspend fun create(credentials: ClientCredentials, name: String): RemoteTag
}

/** [TagService] with android-library's system tag operations (android-library#2238), also for SSO accounts. */
@Singleton
class LibraryTagService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : TagService {

    override suspend fun inUse(credentials: ClientCredentials): List<RemoteTag> =
        run(credentials) { ReadSystemTagsInUseRemoteOperation().execute(it).dataOrThrow() }.map { it.toRemote() }

    override suspend fun all(credentials: ClientCredentials): List<RemoteTag> =
        run(credentials) { ReadSystemTagsRemoteOperation().execute(it).dataOrThrow() }.map { it.toRemote() }

    override suspend fun tagsOf(credentials: ClientCredentials, fileId: Long): List<RemoteTag> =
        run(credentials) { ReadFileSystemTagsRemoteOperation(fileId).execute(it).dataOrThrow() }.map { it.toRemote() }

    override suspend fun files(credentials: ClientCredentials, tagId: Long): List<RemotePhoto> =
        run(credentials) { ReadSystemTagFilesRemoteOperation(tagId).execute(it).dataOrThrow() }
            .map { it.toRemotePhoto() }

    override suspend fun fileIds(credentials: ClientCredentials, tagId: Long): Set<Long> = run(credentials) {
        ReadSystemTagFilesRemoteOperation(tagId, PhotoPropertySet.MINIMAL).execute(it).dataOrThrow()
    }.mapTo(mutableSetOf()) { it.fileId }

    override suspend fun assign(credentials: ClientCredentials, fileId: Long, tagId: Long) {
        run(credentials) { client ->
            val result = AssignSystemTagRemoteOperation(fileId, tagId).execute(client)
            if (!result.isSuccess) throw result.toNetworkException()
        }
    }

    override suspend fun unassign(credentials: ClientCredentials, fileId: Long, tagId: Long) {
        run(credentials) { client ->
            val result = UnassignSystemTagRemoteOperation(fileId, tagId).execute(client)
            if (!result.isSuccess) throw result.toNetworkException()
        }
    }

    override suspend fun create(credentials: ClientCredentials, name: String): RemoteTag {
        val created = run(credentials) { CreateSystemTagRemoteOperation(name).execute(it) }
        if (created.isSuccess) return created.resultData.toRemote()
        val error: NetworkException = created.toNetworkException()
        if (created.httpCode != HTTP_CONFLICT) throw error
        return all(credentials).firstOrNull { it.name.equals(name, ignoreCase = true) } ?: throw error
    }

    private suspend fun <T> run(credentials: ClientCredentials, block: (NextcloudClient) -> T): T =
        certificates.retrying {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                block(clients.nextcloudClient(credentials))
            }
        }

    private fun SystemTag.toRemote() = RemoteTag(
        id = id,
        name = name,
        userVisible = userVisible,
        userAssignable = userAssignable,
        canAssign = canAssign,
        color = color,
        count = filesAssigned,
        coverFileId = referenceFileId,
    )

    private companion object {
        const val HTTP_CONFLICT = 409
    }
}
