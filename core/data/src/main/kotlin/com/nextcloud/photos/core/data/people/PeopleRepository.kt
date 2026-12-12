/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.people

import androidx.room.withTransaction
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.domain.extras.CollageRect
import com.nextcloud.photos.core.domain.extras.StickerSubjects
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.ArchivePaths
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.NameProblem
import com.nextcloud.photos.core.model.People
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.model.PhotoFace
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.people.PeopleService
import com.nextcloud.photos.core.network.people.RemoteFace
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** A name the server or this device refused (PE-3); [problem] says why. */
class PersonNameException(val problem: NameProblem) : Exception("Name refused: $problem")

/**
 * The people of the Recognize app (SPEC §7.9 PE-1…PE-5, as iOS): the list with counts and face covers, a person's
 * photos (from any folder), and renaming, merging, "Not this person", moving photos to another person and removing a
 * person, which need the server (Recognize decides; as iOS, nothing waits in the outbox). Everything read is kept in
 * the account's library database, so people and their photos show offline. Hiding a person is kept on this device
 * only. Network failures come as [NetworkException]; a server without a usable Recognize API key answers 403
 * (`isNoAccess`).
 */
@Suppress("TooManyFunctions") // the People screen, a person's grid and the deep links share the stored people
@Singleton
class PeopleRepository @Inject constructor(
    private val databases: LibraryDatabases,
    private val credentials: AccountCredentialsProvider,
    private val service: PeopleService,
    private val clock: Clock,
) {
    /** Every person known here, hidden ones too, most faces first (PE-2). */
    fun people(account: AccountId): Flow<List<Person>> = databases.get(account).personDao().observeAll()
        .map { rows -> People.sorted(rows.map { it.toPerson() }) }
        .distinctUntilChanged()

    fun person(account: AccountId, id: Long): Flow<Person?> = databases.get(account).personDao().observe(id)
        .map { it?.toPerson() }
        .distinctUntilChanged()

    /** Whether the person's photos (or the unassigned faces, PE-4) were read before, so the grid can show offline. */
    fun contentFetched(account: AccountId, id: Long): Flow<Boolean> {
        val dao = databases.get(account).personDao()
        val fetched = if (id == People.UNASSIGNED_ID) {
            dao.observeHasItems(id)
        } else {
            dao.observe(id).map { it?.contentFetchedAt != null }
        }
        return fetched.distinctUntilChanged()
    }

    /** The person a `person/<name>` link names (SPEC §4.6), by the server's name. */
    suspend fun named(account: AccountId, name: String): Person? =
        databases.get(account).personDao().named(name)?.toPerson()

    /** Reads the people list (PE-2); people the server does not list any more are forgotten with their photos. */
    suspend fun refreshList(account: Account) {
        val people = service.people(credentials.credentials(account))
        val db = databases.get(account.id)
        db.withTransaction {
            val dao = db.personDao()
            val previous = dao.all().associateBy { it.id }
            dao.replace(people.mapNotNull { person -> person.id?.let { person.toEntity(it, previous[it]) } })
        }
    }

    /**
     * Reads the photos of the person [id] (PE-3), from any folder: images and videos, not archived ones, not ones whose
     * delete is queued. A person the server does not know any more is forgotten. [People.UNASSIGNED_ID] reads the
     * faces Recognize put in no cluster (PE-4).
     */
    suspend fun refreshContent(account: Account, id: Long) {
        val db = databases.get(account.id)
        val name = if (id == People.UNASSIGNED_ID) null else db.personDao().get(id)?.name ?: return
        val faces = try {
            service.faces(credentials.credentials(account), name)
        } catch (e: NetworkException) {
            if (e.httpStatus == HTTP_NOT_FOUND) refreshList(account)
            throw e
        }
        db.withTransaction {
            val deleted = db.outboxDao().pendingDeleteFileIds().toSet()
            val items = faces
                .filter { it.isMedia() && !ArchivePaths.isArchived(it.photo.path) && it.photo.fileId !in deleted }
                .map { it.toItem(id) }
            db.personDao().replaceContent(id, items, clock.millis())
        }
    }

    /**
     * The photos of [name]'s sticker pack (SPEC §8, as iOS `stickerPackPhotos`) with the person's face in each (unit
     * coordinates, origin top left), best first: the person's photos are read again first.
     */
    suspend fun stickerPackPhotos(account: Account, name: String): List<Pair<MediaItem, CollageRect>> {
        val person = named(account.id, name) ?: return emptyList()
        refreshContent(account, person.id)
        val faces = HashMap<Long, CollageRect>()
        val items = HashMap<Long, MediaItem>()
        databases.get(account.id).personDao().itemsOf(person.id).forEach { face ->
            val x = face.faceX ?: return@forEach
            val y = face.faceY ?: return@forEach
            val width = face.faceWidth ?: return@forEach
            val height = face.faceHeight ?: return@forEach
            faces[face.fileId] = CollageRect(x, y, width, height)
            items[face.fileId] = face.toMediaItem()
        }
        return StickerSubjects.packPhotos(items.values.toList(), faces).mapNotNull { id ->
            items[id]?.let { item -> faces[id]?.let { item to it } }
        }
    }

    /**
     * The faces Recognize found in [item] (the info pane, as iOS `faces(in:)`), left to right; the names as known here
     * (a rename shows at once), unnamed people and faces of nobody without a name. Needs the server; failures come as
     * [NetworkException].
     */
    suspend fun faces(account: Account, item: MediaItem): List<PhotoFace> {
        val detections = service.detections(credentials.credentials(account), item.path)
        val known = databases.get(account.id).personDao().all().associateBy { it.id }
        return detections.map { detection ->
            val id = detection.clusterId
            val name = (id?.let { known[it]?.name } ?: detection.title.takeIf { id != null })
                ?.takeUnless { People.isUnnamed(it) || it.isBlank() }
            PhotoFace(id, name, detection.box)
        }.sortedBy { it.box.x }
    }

    /**
     * Names or renames the person (PE-3); names that are empty, all digits, contain a slash or are another person's
     * are refused with [PersonNameException] before anything is sent.
     */
    suspend fun rename(account: Account, id: Long, name: String) {
        val db = databases.get(account.id)
        val dao = db.personDao()
        val person = dao.get(id) ?: return
        val newName = name.trim()
        if (newName == person.name) return
        val others = dao.all().map { it.toPerson() }
        People.problem(newName, others, person.toPerson())?.let { throw PersonNameException(it) }
        takenOn(HTTP_PRECONDITION_FAILED) { service.rename(credentials.credentials(account), person.name, newName) }
        dao.rename(id, newName)
    }

    /**
     * Merges the person [from] into [into] (PE-3, as the web and iOS): every face of [from] goes to [into], then
     * [from] is deleted. The faces are read fresh from the server first.
     */
    suspend fun merge(account: Account, from: Long, into: Long) {
        if (from == into) return
        val db = databases.get(account.id)
        val dao = db.personDao()
        val source = dao.get(from) ?: return
        val target = dao.get(into) ?: return
        val credentials = credentials.credentials(account)
        val faces = service.faces(credentials, source.name)
        faces.forEach { service.moveFace(credentials, it.childName, source.name, target.name) }
        service.delete(credentials, source.name)
        db.withTransaction {
            val moved = dao.itemsOf(from).map { it.copy(personId = into) }
            dao.upsertItems(moved)
            dao.changeCount(into, faces.size)
            dao.delete(from)
            dao.deleteOrphanItems()
        }
        refreshQuietly(account)
    }

    /**
     * "Not this person" for the photos [fileIds] of the person [id] (PE-3): their faces of the person are taken from it
     * (Recognize remembers, so they do not come back). Returns how many photos left the person.
     */
    suspend fun removeFromPerson(account: Account, id: Long, fileIds: Collection<Long>): Int {
        val db = databases.get(account.id)
        val dao = db.personDao()
        val person = dao.get(id) ?: return 0
        val faces = dao.faces(id, fileIds.toList())
        val credentials = credentials.credentials(account)
        faces.forEach { service.removeFace(credentials, person.name, it.childName) }
        db.withTransaction {
            dao.deleteFaces(id, faces.map { it.detectionId })
            dao.changeCount(id, -faces.size)
        }
        return faces.map { it.fileId }.distinct().size
    }

    /**
     * Gives the faces of the person [from] in [fileIds] to another person (PE-3, "Move to another person…"): the
     * person [to], or a new person named [newName] (created first, PE-3 "create a person"). From
     * [People.UNASSIGNED_ID] it is PE-4's "Assign to person…" of unassigned faces. Returns how many photos moved.
     */
    suspend fun moveToPerson(
        account: Account,
        from: Long,
        fileIds: Collection<Long>,
        to: Long?,
        newName: String?,
    ): Int {
        val db = databases.get(account.id)
        val dao = db.personDao()
        val source = if (from == People.UNASSIGNED_ID) null else dao.get(from)?.name ?: return 0
        val credentials = credentials.credentials(account)
        val target = when {
            to != null -> dao.get(to)?.name ?: return 0
            newName != null -> createPerson(account, newName)
            else -> return 0
        }
        val faces = dao.faces(from, fileIds.toList())
        faces.forEach { service.moveFace(credentials, it.childName, source, target) }
        db.withTransaction {
            dao.deleteFaces(from, faces.map { it.detectionId })
            dao.changeCount(from, -faces.size)
            to?.let { id -> dao.upsertItems(faces.map { it.copy(personId = id) }) }
        }
        refreshQuietly(account)
        return faces.map { it.fileId }.distinct().size
    }

    /** Removes the person on the server (PE-3); the photos stay, their faces then belong to nobody. */
    suspend fun delete(account: Account, id: Long) {
        val db = databases.get(account.id)
        val person = db.personDao().get(id) ?: return
        service.delete(credentials.credentials(account), person.name)
        db.withTransaction {
            db.personDao().delete(id)
            db.personDao().deleteOrphanItems()
        }
    }

    /** Hides the person from the People list on this device, or shows it again (as iOS; Recognize cannot hide). */
    suspend fun setHidden(account: AccountId, id: Long, hidden: Boolean) {
        databases.get(account).personDao().setHidden(id, hidden)
    }

    private suspend fun createPerson(account: Account, name: String): String {
        val trimmed = name.trim()
        val others = databases.get(account.id).personDao().all().map { it.toPerson() }
        People.problem(trimmed, others)?.let { throw PersonNameException(it) }
        takenOn(HTTP_NOT_ALLOWED) { service.create(credentials.credentials(account), trimmed) }
        return trimmed
    }

    /** Runs [block]; the server's answer [status] means another person has the name. */
    private suspend fun takenOn(status: Int, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: NetworkException) {
            throw if (e.httpStatus == status) PersonNameException(NameProblem.TAKEN) else e
        }
    }

    /** The list again after a change on the server: new counts and covers; a failure keeps what is shown. */
    private suspend fun refreshQuietly(account: Account) {
        try {
            refreshList(account)
        } catch (e: NetworkException) {
            if (e.failure == NetworkFailure.UNAUTHORIZED) throw e
        }
    }

    private fun RemoteFace.isMedia() = photo.mimeType.startsWith(IMAGE) || photo.mimeType.startsWith(VIDEO)

    private companion object {
        const val IMAGE = "image/"
        const val VIDEO = "video/"
        const val HTTP_NOT_FOUND = 404
        const val HTTP_NOT_ALLOWED = 405
        const val HTTP_PRECONDITION_FAILED = 412
    }
}
