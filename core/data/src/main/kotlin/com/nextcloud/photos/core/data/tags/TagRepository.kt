/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.tags

import androidx.room.withTransaction
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.data.outbox.TagChanges
import com.nextcloud.photos.core.database.library.LibraryDatabase
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.ArchivePaths
import com.nextcloud.photos.core.model.Tag
import com.nextcloud.photos.core.model.Tags
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.tags.RemoteTag
import com.nextcloud.photos.core.network.tags.TagService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** The tags the tag picker offers, and whether they come from the device because the server could not be reached. */
data class PickerTags(val tags: List<Tag>, val offline: Boolean)

/**
 * System tags (SPEC §7.10, TG-1…TG-3, as iOS): the tags on the user's photos with counts and covers, a tag's photos
 * (from any folder), the tags of a photo, and giving, taking and creating tags. Everything is kept in the account's
 * library database, so tags and their photos show offline and search finds photos by tag (SR-3); changes go through
 * the outbox. Who has which tag is copied from the server by [refreshMembers] (as iOS `LabelSync`).
 */
@Suppress("TooManyFunctions") // the tag screens, the picker and the member copy share the stored tags
@Singleton
class TagRepository @Inject constructor(
    private val databases: LibraryDatabases,
    private val credentials: AccountCredentialsProvider,
    private val service: TagService,
    private val outbox: Outbox,
    private val clock: Clock,
) {
    /** The tags on the user's photos (TG-1), by name. */
    fun inUse(account: AccountId): Flow<List<Tag>> = databases.get(account).tagDao().observeInUse()
        .map { rows -> rows.map { it.toTag() } }
        .distinctUntilChanged()

    fun tag(account: AccountId, id: Long): Flow<Tag?> = databases.get(account).tagDao().observe(id)
        .map { it?.toTag() }
        .distinctUntilChanged()

    /** Whether the tag's photos were read before, so its grid can show offline. */
    fun contentFetched(account: AccountId, id: Long): Flow<Boolean> = databases.get(account).tagDao().observe(id)
        .map { it?.tag?.contentFetchedAt != null }
        .distinctUntilChanged()

    /** The tags of a photo, by name (the info pane, SPEC §7.4). */
    fun tagsOf(account: AccountId, fileId: Long): Flow<List<Tag>> =
        databases.get(account).tagDao().observeTagsOf(fileId)
            .map { tags -> tags.map { it.toTag() } }
            .distinctUntilChanged()

    /** Reads the tags on the user's images with their counts and covers (TG-1). */
    suspend fun refreshList(account: Account) {
        val tags = service.inUse(credentials.credentials(account))
        val db = databases.get(account.id)
        db.withTransaction { mergeInUse(db, tags) }
    }

    /**
     * Reads the photos of the tag [id] (TG-3), from any folder: images and videos, not archived ones, not ones whose
     * delete is queued. Who has the tag is replaced with the answer, and changes still queued are applied again.
     */
    suspend fun refreshContent(account: Account, id: Long) {
        val files = service.files(credentials.credentials(account), id)
        val db = databases.get(account.id)
        db.withTransaction {
            val deleted = db.outboxDao().pendingDeleteFileIds().toSet()
            val items = files
                .filter { it.isMedia() && !ArchivePaths.isArchived(it.path) && it.fileId !in deleted }
                .map { it.toTagItem(id) }
            db.tagDao().replaceContent(id, files.map { it.fileId }, items, clock.millis())
            TagChanges.reapplyPending(db)
        }
    }

    /** Reads the tags of the photo [fileId] (info pane); changes still queued are applied again. */
    suspend fun refreshTagsOf(account: Account, fileId: Long) {
        val tags = service.tagsOf(credentials.credentials(account), fileId)
        val db = databases.get(account.id)
        db.withTransaction {
            storeTags(db, tags)
            db.tagDao().setTagsOf(fileId, tags.map { it.id })
            TagChanges.reapplyPending(db)
        }
    }

    /**
     * The tags the tag picker offers (visible, user-assignable ones; as iOS `assignableTags`), by name: from the
     * server, or the ones known on the device when it cannot be reached. Tags deleted on the server are forgotten.
     */
    suspend fun pickerTags(account: Account): PickerTags {
        val db = databases.get(account.id)
        val offline = try {
            val tags = service.all(credentials.credentials(account))
            db.withTransaction {
                storeTags(db, tags)
                val dao = db.tagDao()
                dao.deleteExcept(tags.map { it.id })
                dao.deleteOrphanMembers()
                dao.deleteOrphanItems()
            }
            false
        } catch (e: NetworkException) {
            PhotosLog.d(TAG, "Tags from the device: ${e.failure}")
            true
        }
        val tags = db.tagDao().all().map { it.toTag() }.filter { it.inPicker }
        return PickerTags(tags, offline)
    }

    /**
     * On how many of [fileIds] each tag is (tag picker). For a few photos the server is asked first (and the answer
     * kept); for many, or offline, the tags known on the device answer (as iOS `tagCounts`).
     */
    suspend fun counts(account: Account, fileIds: List<Long>): Map<Long, Int> {
        if (fileIds.size <= ASK_SERVER_UP_TO) {
            coroutineScope {
                fileIds.map { fileId -> async { runCatching { refreshTagsOf(account, fileId) }.exceptionOrNull() } }
                    .awaitAll()
                    .firstOrNull { it is CancellationException }
                    ?.let { throw it }
            }
        }
        return databases.get(account.id).tagDao().membersOf(fileIds).groupingBy { it.tagId }.eachCount()
    }

    /** Gives the photos the tag ([assign]) or takes it from them, through the outbox; returns how many change. */
    suspend fun setTag(account: AccountId, fileIds: List<Long>, tag: Tag, assign: Boolean): Int =
        outbox.setTag(account, fileIds, tag, assign)

    /**
     * Creates a tag (needs the server, which gives it its id); an existing tag of that name is returned instead.
     * Fails with [NetworkFailure.OTHER] for an empty name.
     */
    suspend fun create(account: Account, name: String): Tag {
        val trimmed = Tags.name(name) ?: throw NetworkException(NetworkFailure.OTHER, "Empty tag name")
        val tag = service.create(credentials.credentials(account), trimmed)
        val db = databases.get(account.id)
        db.withTransaction { storeTags(db, listOf(tag)) }
        return tag.toTag()
    }

    /**
     * Copies who has which tag from the server (as iOS `LabelSync`): one listing of the tags in use; the files of a tag
     * only when its count changed or they were read more than a day ago. Never while changes wait in the outbox: a tag
     * given there must not be taken away by a listing made before it reached the server. Returns how many tags had
     * their files read.
     */
    suspend fun refreshMembers(account: Account): Int {
        val db = databases.get(account.id)
        if (db.outboxDao().pendingFileIds().isNotEmpty()) return 0
        val credentials = credentials.credentials(account)
        val tags = service.inUse(credentials)
        val stored = db.withTransaction {
            mergeInUse(db, tags)
            db.tagDao().all().associateBy { it.id }
        }
        val now = clock.millis()
        var read = 0
        for (tag in tags) {
            val known = stored[tag.id]
            val readAt = known?.membersReadAt
            val stale = readAt == null || now - readAt >= FULL_REFRESH_MS
            if (!stale && known?.membersCount == tag.count) continue
            val ids = service.fileIds(credentials, tag.id)
            db.withTransaction {
                // A change queued meanwhile wins; the next refresh reads the tag again.
                if (db.outboxDao().pendingFileIds().isEmpty()) {
                    db.tagDao().setMembers(tag.id, ids)
                    db.tagDao().setMembersRead(tag.id, tag.count ?: UNKNOWN, now)
                }
            }
            read++
        }
        return read
    }

    private suspend fun mergeInUse(db: LibraryDatabase, tags: List<RemoteTag>) {
        val dao = db.tagDao()
        val previous = dao.all().associateBy { it.id }
        dao.upsert(tags.map { it.toEntity(previous[it.id], withCount = true) })
        dao.clearCountsExcept(tags.map { it.id })
    }

    /** Keeps tags just read without touching their counts. */
    private suspend fun storeTags(db: LibraryDatabase, tags: List<RemoteTag>) {
        val dao = db.tagDao()
        val previous = dao.all().associateBy { it.id }
        dao.upsert(tags.map { it.toEntity(previous[it.id], withCount = false) })
    }

    private fun com.nextcloud.photos.core.network.index.RemotePhoto.isMedia() =
        mimeType.startsWith(IMAGE) || mimeType.startsWith(VIDEO)

    private companion object {
        const val TAG = "TagRepository"
        const val IMAGE = "image/"
        const val VIDEO = "video/"

        /** For up to this many photos the tag picker asks the server for their tags (as iOS). */
        const val ASK_SERVER_UP_TO = 20

        /** The files of a tag are read again after a day, even when its count did not change (as iOS). */
        const val FULL_REFRESH_MS = 24 * 60 * 60 * 1000L
    }
}
