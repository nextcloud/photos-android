/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.index.RemotePhoto
import com.nextcloud.photos.core.network.tags.RemoteTag
import com.nextcloud.photos.core.network.tags.TagService

/**
 * System tags in memory (SPEC §7.10): tags and which files have them, as the server keeps them. [failure] fails every
 * request; [forbidden] tags may not be given or taken (403).
 */
class FakeTagService : TagService {
    val tags = linkedMapOf<Long, RemoteTag>()

    /** Which files have each tag. */
    val members = mutableMapOf<Long, MutableSet<Long>>()

    /** What [files] answers: the photos the server knows, by file id. */
    val photos = mutableMapOf<Long, RemotePhoto>()

    var failure: NetworkFailure? = null
    val forbidden = mutableSetOf<Long>()

    /** Only admins may create tags on this server: [create] answers 403. */
    var refuseCreate = false

    /** Every request, e.g. "inUse", "files 3", "assign 10 3", "create Beach". */
    val requests = mutableListOf<String>()

    private var nextId = FIRST_ID

    fun put(tag: RemoteTag, vararg photos: RemotePhoto) {
        tags[tag.id] = tag
        members.getOrPut(tag.id) { mutableSetOf() } += photos.map { it.fileId }
        photos.forEach { this.photos[it.fileId] = it }
    }

    private fun check(request: String) {
        requests += request
        failure?.let { throw NetworkException(it) }
    }

    override suspend fun inUse(credentials: ClientCredentials): List<RemoteTag> {
        check("inUse")
        return tags.values.mapNotNull { tag ->
            val files = members[tag.id].orEmpty().filter { photos[it]?.mimeType?.startsWith("image/") == true }
            if (files.isEmpty()) null else tag.copy(count = files.size, coverFileId = files.max())
        }
    }

    override suspend fun all(credentials: ClientCredentials): List<RemoteTag> {
        check("all")
        return tags.values.toList()
    }

    override suspend fun tagsOf(credentials: ClientCredentials, fileId: Long): List<RemoteTag> {
        check("tagsOf $fileId")
        return tags.values.filter { fileId in members[it.id].orEmpty() }
    }

    override suspend fun files(credentials: ClientCredentials, tagId: Long): List<RemotePhoto> {
        check("files $tagId")
        return members[tagId].orEmpty().mapNotNull { photos[it] }
    }

    override suspend fun fileIds(credentials: ClientCredentials, tagId: Long): Set<Long> {
        check("fileIds $tagId")
        return members[tagId].orEmpty().toSet()
    }

    override suspend fun assign(credentials: ClientCredentials, fileId: Long, tagId: Long) {
        check("assign $fileId $tagId")
        if (tagId in forbidden) throw NetworkException(NetworkFailure.OTHER, "Forbidden", httpStatus = FORBIDDEN)
        if (tagId !in tags) throw NetworkException(NetworkFailure.OTHER, "No tag", httpStatus = PRECONDITION_FAILED)
        members.getOrPut(tagId) { mutableSetOf() } += fileId
    }

    override suspend fun unassign(credentials: ClientCredentials, fileId: Long, tagId: Long) {
        check("unassign $fileId $tagId")
        if (tagId in forbidden) throw NetworkException(NetworkFailure.OTHER, "Forbidden", httpStatus = FORBIDDEN)
        members[tagId]?.remove(fileId)
    }

    override suspend fun create(credentials: ClientCredentials, name: String): RemoteTag {
        check("create $name")
        if (refuseCreate) throw NetworkException(NetworkFailure.OTHER, "Forbidden", httpStatus = FORBIDDEN)
        tags.values.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { return it }
        val tag = RemoteTag(nextId++, name)
        tags[tag.id] = tag
        return tag
    }

    private companion object {
        const val FIRST_ID = 100L
        const val FORBIDDEN = 403
        const val PRECONDITION_FAILED = 412
    }
}
