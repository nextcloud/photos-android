/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.tags

import androidx.room.withTransaction
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.database.library.LibraryDatabase
import com.nextcloud.photos.core.database.library.NamedMember
import com.nextcloud.photos.core.database.library.TagEntity
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.CullingCommand
import com.nextcloud.photos.core.model.CullingMark
import com.nextcloud.photos.core.model.CullingTags
import com.nextcloud.photos.core.model.CullingTags.Meaning
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.tags.RemoteTag
import com.nextcloud.photos.core.network.tags.TagService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Why a rating or flag could not be given (as iOS `CullingError`). */
class CullingException(val reason: Reason, val names: List<String> = emptyList()) : Exception(reason.name) {
    enum class Reason {
        /** The server has no system tags (the Collaborative tags app is off). */
        UNAVAILABLE,

        /** The tags do not exist yet and the server cannot be reached to create them. */
        NEEDS_CONNECTION,

        /** The server lets only administrators create tags; [names] are the ones to ask for. */
        CANNOT_CREATE_TAGS,
    }
}

/**
 * Ratings and flags (SPEC §7.8, as iOS §15.2 `CullingStore` and `SessionModel+Culling`): collaborative system tags
 * named "★"…"★★★★★", "Pick" and "Rejected", given through the outbox like any tag (optimistic, offline, synced to
 * every device and the web). What the index knows of them is what [TagRepository.refreshMembers] copied and what
 * this device changed since.
 */
@Singleton
class CullingRepository @Inject constructor(
    private val databases: LibraryDatabases,
    private val credentials: AccountCredentialsProvider,
    private val service: TagService,
    private val outbox: Outbox,
    private val features: ServerFeaturesRepository,
) {
    /** Every rated or flagged file and its mark, again whenever one changes (here or by the tag refresh). */
    fun marks(account: AccountId): Flow<Map<Long, CullingMark>> =
        databases.get(account).tagDao().observeNamedMembers(CullingTags.allNames)
            .map(::marksOf)
            .distinctUntilChanged()

    /** The marks the index has for these files (files without one are missing). */
    suspend fun marksOf(account: AccountId, fileIds: Collection<Long>): Map<Long, CullingMark> =
        marksOf(namesOf(databases.get(account), fileIds))

    /** Whether the server can keep ratings (it has system tags). */
    suspend fun available(account: Account): Boolean = features.observeCurrent(account)?.systemTags == true

    /**
     * Applies a key or menu command to the files (a stack's copies included by the caller). Returns the marks they
     * had before, for Undo.
     */
    suspend fun apply(account: Account, command: CullingCommand, fileIds: List<Long>): Map<Long, CullingMark> {
        val before = marksOf(account.id, fileIds)
        val targets = fileIds.associateWith { command.applied(before[it] ?: CullingMark.NONE) }
        setMarks(account, targets, fileIds)
        return before
    }

    /**
     * Gives each file the mark in [marks] (missing: none). Only the tags that differ change; tags that the server
     * does not have yet are looked up there or created first.
     *
     * @throws CullingException when the tags are not there and cannot be made
     */
    suspend fun setMarks(account: Account, marks: Map<Long, CullingMark>, fileIds: List<Long>) {
        if (!available(account)) throw CullingException(CullingException.Reason.UNAVAILABLE)
        val db = databases.get(account.id)
        val current = namesOf(db, fileIds).groupBy({ it.fileId }, { it.name })
        val plans = fileIds.distinct().associateWith { id ->
            CullingTags.changes(current[id].orEmpty(), marks[id] ?: CullingMark.NONE)
        }.filterValues { !it.isEmpty }
        if (plans.isEmpty()) return
        val tags = tagsFor(account, db, plans.values.flatMapTo(mutableSetOf()) { it.add })
        val byName = db.tagDao().named(CullingTags.allNames).associateBy { it.name }
        val removals = mutableMapOf<TagEntity, MutableList<Long>>()
        val additions = mutableMapOf<TagEntity, MutableList<Long>>()
        plans.forEach { (fileId, change) ->
            change.remove.forEach { name -> byName[name]?.let { removals.getOrPut(it) { mutableListOf() } += fileId } }
            change.add.forEach { meaning ->
                tags[meaning]?.let { additions.getOrPut(it) { mutableListOf() } += fileId }
            }
        }
        removals.forEach { (tag, ids) -> outbox.setTag(account.id, ids, tag.toTag(), assign = false) }
        additions.forEach { (tag, ids) -> outbox.setTag(account.id, ids, tag.toTag(), assign = true) }
    }

    /**
     * The server's tags for these meanings: from the index, else looked up on the server, else created there
     * (collaborative: visible and assignable for everyone, as the web's tag picker makes them).
     */
    private suspend fun tagsFor(
        account: Account,
        db: LibraryDatabase,
        meanings: Set<Meaning>,
    ): Map<Meaning, TagEntity> {
        val result = known(db).toMutableMap()
        val missing = meanings.filterNot { it in result }
        if (missing.isEmpty()) return result
        val credentials = credentials.credentials(account)
        val server = try {
            service.all(credentials)
        } catch (e: NetworkException) {
            throw needsConnection(e)
        }
        val found = server.sortedBy { it.id }.mapNotNull { tag -> CullingTags.meaning(tag.name)?.let { it to tag } }
            .filter { (meaning, _) -> meaning in missing }
            .distinctBy { it.first }
        remember(db, found.map { it.second })
        found.forEach { (meaning, tag) -> result.putIfAbsent(meaning, tag.toEntity(null, withCount = false)) }
        val refused = mutableListOf<String>()
        for (meaning in missing.filterNot { it in result }) {
            val name = CullingTags.name(meaning) ?: continue
            val created = create(credentials, name)
            if (created == null) {
                refused += name
            } else {
                remember(db, listOf(created))
                result[meaning] = created.toEntity(null, withCount = false)
            }
        }
        if (refused.isNotEmpty()) throw CullingException(CullingException.Reason.CANNOT_CREATE_TAGS, refused)
        return result
    }

    /** Creates the tag; null when the server lets only admins create tags (403, or 400 on some versions). */
    private suspend fun create(credentials: ClientCredentials, name: String): RemoteTag? = try {
        service.create(credentials, name)
    } catch (e: NetworkException) {
        when {
            e.httpStatus == HTTP_FORBIDDEN || e.httpStatus == HTTP_BAD_REQUEST -> null
            e.failure == NetworkFailure.UNREACHABLE -> throw needsConnection(e)
            else -> throw e
        }
    }

    private fun needsConnection(cause: Throwable) =
        CullingException(CullingException.Reason.NEEDS_CONNECTION).apply { initCause(cause) }

    /** Notes tags found or created on the server, so the next rating needs no lookup. */
    private suspend fun remember(db: LibraryDatabase, tags: List<RemoteTag>) {
        if (tags.isEmpty()) return
        db.withTransaction {
            val dao = db.tagDao()
            val previous = dao.all().associateBy { it.id }
            dao.upsert(tags.map { it.toEntity(previous[it.id], withCount = false) })
        }
    }

    /** The culling tags the index knows, by meaning; of two of one meaning (another case) the older one. */
    private suspend fun known(db: LibraryDatabase): Map<Meaning, TagEntity> = buildMap {
        db.tagDao().named(CullingTags.allNames).forEach { tag ->
            CullingTags.meaning(tag.name)?.let { putIfAbsent(it, tag) }
        }
    }

    private suspend fun namesOf(db: LibraryDatabase, fileIds: Collection<Long>): List<NamedMember> =
        fileIds.distinct().chunked(CHUNK).flatMap { db.tagDao().namedMembersOf(it, CullingTags.allNames) }

    private fun marksOf(members: List<NamedMember>): Map<Long, CullingMark> =
        members.groupBy({ it.fileId }, { it.name })
            .mapValues { (_, names) -> CullingTags.mark(names) }
            .filterValues { !it.isEmpty }

    private companion object {
        /** File ids per query, well below SQLite's limit of variables. */
        const val CHUNK = 500
        const val HTTP_FORBIDDEN = 403
        const val HTTP_BAD_REQUEST = 400
    }
}
