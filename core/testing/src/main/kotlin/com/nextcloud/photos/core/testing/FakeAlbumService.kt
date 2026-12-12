/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.network.AlbumService
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.RemoteAlbum
import com.nextcloud.photos.core.network.RemoteAlbumItem

/**
 * An in-memory Photos album tree that answers like Nextcloud 33 (405 for an existing name, 409 for a file in the album
 * already, 412 for a rename onto another album, 404 for what is gone). [files] are the user's files by path;
 * [failure] makes every call fail. [calls] records what was asked; calls on [shared] albums say "shared".
 */
@Suppress("TooManyFunctions") // one per album request, as AlbumService
class FakeAlbumService(var files: Map<String, RemoteAlbumItem> = emptyMap()) : AlbumService {
    val albums = linkedMapOf<String, MutableList<RemoteAlbumItem>>()
    val locations = mutableMapOf<String, String>()
    val descriptions = mutableMapOf<String, String>()
    val covers = mutableMapOf<String, Long>()

    /** Smart filters (AL-6) per album, as their JSON. */
    val filters = mutableMapOf<String, String>()

    /** What the server adds for an album's filters: [filtered] is called with the filters' JSON. */
    var filtered: (String) -> List<RemoteAlbumItem> = { emptyList() }

    /** Collaborators per album; a new link gets [nextLinkToken]. */
    val collaborators = mutableMapOf<String, List<AlbumCollaborator>>()

    /** Users and groups the server knows, for [searchSharees] and to refuse unknown ones (as the server does). */
    var sharees: List<AlbumCollaborator> = emptyList()
    var nextLinkToken = "Token0123456789abcdefABCDEF01234"
    val calls = mutableListOf<String>()
    var failure: NetworkException? = null

    /** Makes the calls it returns an exception for fail (by the call as [calls] records it, "add Album /path"). */
    var failing: (call: String) -> NetworkException? = { null }

    /** Albums shared with the user (SH-3), by server name `"<title> (<owner>)"`, with their owner in [owners]. */
    val shared = linkedMapOf<String, MutableList<RemoteAlbumItem>>()
    val owners = mutableMapOf<String, AlbumCollaborator>()

    /** Adds an album [owner] shared with the user, named as the server names it. */
    fun share(title: String, owner: AlbumCollaborator, items: List<RemoteAlbumItem> = emptyList()): String {
        val name = "$title (${owner.id})"
        shared[name] = items.toMutableList()
        owners[name] = owner
        return name
    }

    override suspend fun sharedAlbums(credentials: ClientCredentials): List<RemoteAlbum> {
        record("list shared albums")
        return shared.keys.map(::remoteShared)
    }

    private fun remoteShared(name: String): RemoteAlbum {
        val items = shared.getValue(name)
        return RemoteAlbum(
            name = name,
            location = "",
            itemCount = items.size,
            lastPhotoFileId = items.lastOrNull()?.fileId,
            dateStart = items.minOfOrNull { it.modifiedTime },
            dateEnd = items.maxOfOrNull { it.modifiedTime },
            collaborators = listOfNotNull(owners[name]),
        )
    }

    private fun tree(shared: Boolean) = if (shared) this.shared else albums

    private fun label(shared: Boolean) = if (shared) "shared " else ""

    override suspend fun albums(credentials: ClientCredentials): List<RemoteAlbum> {
        record("albums")
        return albums.keys.map(::remote)
    }

    private fun remote(name: String): RemoteAlbum {
        val items = albums.getValue(name)
        return RemoteAlbum(
            name = name,
            location = locations[name].orEmpty(),
            itemCount = items.size,
            lastPhotoFileId = items.lastOrNull()?.fileId,
            dateStart = items.minOfOrNull { it.modifiedTime },
            dateEnd = items.maxOfOrNull { it.modifiedTime },
            coverFileId = covers[name]?.takeIf { it > 0 },
            description = descriptions[name],
            collaborators = collaborators[name].orEmpty(),
            filters = filters[name],
        )
    }

    override suspend fun setFilters(credentials: ClientCredentials, album: String, filters: String) {
        record("filters $album $filters")
        val items = albums[album] ?: throw status(HTTP_NOT_FOUND)
        this.filters[album] = filters
        items.removeAll { it.origin == "filters" }
        items += filtered(filters).map { it.copy(origin = "filters") }
    }

    override suspend fun album(credentials: ClientCredentials, album: String, shared: Boolean): RemoteAlbum {
        record("album ${label(shared)}$album")
        if (album !in tree(shared)) throw status(HTTP_NOT_FOUND)
        return if (shared) remoteShared(album) else remote(album)
    }

    override suspend fun setCollaborators(
        credentials: ClientCredentials,
        album: String,
        collaborators: List<AlbumCollaborator>,
    ) {
        record("share $album ${collaborators.joinToString(",") { it.key }}")
        if (album !in albums) throw status(HTTP_NOT_FOUND)
        val known = sharees.map { it.key }.toSet()
        if (collaborators.any { it.type != AlbumCollaborator.Type.LINK && it.key !in known }) {
            throw status(HTTP_BAD_REQUEST)
        }
        val oldLink = this.collaborators[album].orEmpty().firstOrNull { it.type == AlbumCollaborator.Type.LINK }
        this.collaborators[album] = collaborators.map {
            if (it.type == AlbumCollaborator.Type.LINK) oldLink ?: it.copy(id = nextLinkToken) else it
        }
    }

    override suspend fun searchSharees(credentials: ClientCredentials, query: String): List<AlbumCollaborator> {
        record("search $query")
        return sharees.filter {
            it.id.contains(query, ignoreCase = true) || it.label.contains(query, ignoreCase = true)
        }
    }

    override suspend fun items(credentials: ClientCredentials, album: String, shared: Boolean): List<RemoteAlbumItem> {
        record("items ${label(shared)}$album")
        return tree(shared)[album]?.toList() ?: throw status(HTTP_NOT_FOUND)
    }

    override suspend fun create(
        credentials: ClientCredentials,
        album: String,
        location: String?,
        description: String?,
    ) {
        record("create $album")
        if (album in albums) throw status(HTTP_METHOD_NOT_ALLOWED)
        albums[album] = mutableListOf()
        location?.let { locations[album] = it }
        description?.let { descriptions[album] = it }
    }

    override suspend fun update(
        credentials: ClientCredentials,
        album: String,
        location: String?,
        description: String?,
        cover: Long?,
    ) {
        record("update $album ${listOfNotNull(location, description, cover).joinToString(" ")}")
        if (album !in albums) throw status(HTTP_NOT_FOUND)
        location?.let { locations[album] = it }
        description?.let { descriptions[album] = it }
        cover?.let { covers[album] = it }
    }

    override suspend fun rename(credentials: ClientCredentials, album: String, newName: String) {
        record("rename $album $newName")
        if (newName in albums) throw status(HTTP_PRECONDITION_FAILED)
        val items = albums.remove(album) ?: throw status(HTTP_NOT_FOUND)
        albums[newName] = items
        locations.remove(album)?.let { locations[newName] = it }
        descriptions.remove(album)?.let { descriptions[newName] = it }
        covers.remove(album)?.let { covers[newName] = it }
    }

    override suspend fun delete(credentials: ClientCredentials, album: String, shared: Boolean) {
        record("delete ${label(shared)}$album")
        tree(shared).remove(album) ?: throw status(HTTP_NOT_FOUND)
    }

    override suspend fun add(credentials: ClientCredentials, album: String, path: String, shared: Boolean) {
        record("add ${label(shared)}$album $path")
        val items = tree(shared)[album] ?: throw status(HTTP_CONFLICT)
        // Only the user's own files, also in a shared album (403 otherwise).
        val file = files[path] ?: throw status(if (shared) HTTP_FORBIDDEN else HTTP_NOT_FOUND)
        if (items.any { it.fileId == file.fileId }) throw status(HTTP_CONFLICT)
        items += file
    }

    override suspend fun remove(credentials: ClientCredentials, album: String, childName: String, shared: Boolean) {
        record("remove ${label(shared)}$album $childName")
        val items = tree(shared)[album] ?: throw status(HTTP_NOT_FOUND)
        if (!items.removeIf { it.childName == childName }) throw status(HTTP_NOT_FOUND)
    }

    private fun record(call: String) {
        failure?.let { throw it }
        failing(call)?.let { throw it }
        calls += call
    }

    private fun status(code: Int) = NetworkException(NetworkFailure.OTHER, "HTTP $code", httpStatus = code)

    private companion object {
        const val HTTP_BAD_REQUEST = 400
        const val HTTP_FORBIDDEN = 403
        const val HTTP_NOT_FOUND = 404
        const val HTTP_METHOD_NOT_ALLOWED = 405
        const val HTTP_CONFLICT = 409
        const val HTTP_PRECONDITION_FAILED = 412
    }
}

/** A file of the user as an album lists it. */
fun albumFile(fileId: Long, path: String = "/Photos/IMG_$fileId.jpg", modifiedTime: Long = ALBUM_FILE_TIME + fileId) =
    RemoteAlbumItem(
        fileId = fileId,
        childName = "$fileId-${path.substringAfterLast('/')}",
        name = path.substringAfterLast('/'),
        ownerPath = path,
        origin = "user",
        mimeType = "image/jpeg",
        size = 1000,
        etag = "etag$fileId",
        modifiedTime = modifiedTime,
        originalDateTime = modifiedTime,
        width = 4000,
        height = 3000,
        latitude = null,
        longitude = null,
        place = null,
        favorite = false,
        permissions = "RGDNVW",
        hasPreview = true,
        hidden = false,
        blurHash = null,
        livePhotoPeer = null,
    )

/** Another user's photo in a shared album (SH-3): no path in the user's files. */
fun othersAlbumFile(fileId: Long, name: String = "IMG_$fileId.jpg") =
    albumFile(fileId, "/$name").copy(ownerPath = null, permissions = "R")

private const val ALBUM_FILE_TIME = 1_700_000_000L
