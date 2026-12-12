/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.model.FaceBox
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.index.RemotePhoto
import com.nextcloud.photos.core.network.people.PeopleService
import com.nextcloud.photos.core.network.people.RemoteDetection
import com.nextcloud.photos.core.network.people.RemoteFace
import com.nextcloud.photos.core.network.people.RemotePerson

/**
 * Recognize's people in memory (SPEC §7.9), as the server keeps them: people by cluster id with their faces, and the
 * unassigned faces. [failure] fails every request; [noAccess] answers 403 as a server without a usable key.
 */
class FakePeopleService : PeopleService {
    /** Cluster id → name ("" while unnamed: the server then uses the id). */
    val titles = linkedMapOf<Long, String>()

    /** Cluster id → its faces. */
    val faces = mutableMapOf<Long, MutableList<RemoteFace>>()
    val unassigned = mutableListOf<RemoteFace>()

    var failure: NetworkFailure? = null
    var noAccess = false

    /** Every request, e.g. "people", "faces Anna", "rename 2 Bob", "remove Anna 1-a.jpg", "move 4-b.jpg 2 Anna". */
    val requests = mutableListOf<String>()

    private var nextId = FIRST_ID
    private var nextDetection = FIRST_ID

    /** A person with a face in each of [photos]; returns its cluster id. */
    fun put(name: String, vararg photos: RemotePhoto, id: Long = nextId++): Long {
        titles[id] = name
        faces.getOrPut(id) { mutableListOf() } += photos.map { face(it) }
        return id
    }

    fun face(photo: RemotePhoto, detectionId: Long = nextDetection++): RemoteFace =
        RemoteFace(detectionId, "$detectionId-${photo.name}", photo, FaceBox(X, Y, SIDE, SIDE))

    private fun nameOf(id: Long): String = titles[id]?.takeIf { it.isNotEmpty() } ?: id.toString()

    private fun idOf(name: String): Long? = titles.keys.firstOrNull { nameOf(it) == name }

    private fun check(request: String) {
        requests += request
        failure?.let { throw NetworkException(it) }
        if (noAccess) throw NetworkException(NetworkFailure.OTHER, "No key", httpStatus = FORBIDDEN)
    }

    private fun fail(status: Int): Nothing =
        throw NetworkException(NetworkFailure.OTHER, "HTTP $status", httpStatus = status)

    override suspend fun people(credentials: ClientCredentials): List<RemotePerson> {
        check("people")
        return titles.keys.mapNotNull { id ->
            val own = faces[id].orEmpty()
            if (own.isEmpty()) {
                null
            } else {
                RemotePerson(id, nameOf(id), own.size, own.last().photo.fileId, own.last().box)
            }
        }.sortedByDescending { it.count }
    }

    override suspend fun faces(credentials: ClientCredentials, name: String?): List<RemoteFace> {
        check("faces ${name ?: "unassigned"}")
        if (name == null) return unassigned.toList()
        val id = idOf(name) ?: fail(NOT_FOUND)
        return faces[id].orEmpty().toList()
    }

    override suspend fun rename(credentials: ClientCredentials, name: String, newName: String) {
        check("rename $name $newName")
        val id = idOf(name) ?: fail(NOT_FOUND)
        if (idOf(newName) != null) fail(PRECONDITION_FAILED)
        titles[id] = newName
    }

    override suspend fun create(credentials: ClientCredentials, name: String) {
        check("create $name")
        if (idOf(name) != null) fail(NOT_ALLOWED)
        titles[nextId++] = name
    }

    override suspend fun delete(credentials: ClientCredentials, name: String) {
        check("delete $name")
        val id = idOf(name) ?: return
        titles.remove(id)
        faces.remove(id)
    }

    override suspend fun removeFace(credentials: ClientCredentials, name: String, childName: String) {
        check("remove $name $childName")
        val id = idOf(name) ?: return
        faces[id]?.removeAll { it.childName == childName }
    }

    override suspend fun moveFace(credentials: ClientCredentials, childName: String, from: String?, to: String) {
        check("move $childName ${from ?: "unassigned"} $to")
        val target = idOf(to) ?: fail(CONFLICT)
        val source = if (from == null) unassigned else faces[idOf(from) ?: fail(NOT_FOUND)].orEmpty().toMutableList()
        val face = source.firstOrNull { it.childName == childName } ?: fail(NOT_FOUND)
        if (from == null) unassigned.remove(face) else faces[idOf(from)]?.remove(face)
        faces.getOrPut(target) { mutableListOf() } += face
    }

    /** Path → the faces Recognize found in that file. */
    val detections = mutableMapOf<String, List<RemoteDetection>>()

    override suspend fun detections(credentials: ClientCredentials, path: String): List<RemoteDetection> {
        check("detections $path")
        return detections[path].orEmpty()
    }

    private companion object {
        const val FIRST_ID = 1L
        const val X = 0.4
        const val Y = 0.3
        const val SIDE = 0.2
        const val FORBIDDEN = 403
        const val NOT_FOUND = 404
        const val NOT_ALLOWED = 405
        const val CONFLICT = 409
        const val PRECONDITION_FAILED = 412
    }
}
