/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.upload

import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.database.uploads.UploadDao
import com.nextcloud.photos.core.database.uploads.UploadDestinationEntity
import com.nextcloud.photos.core.database.uploads.UploadEntity
import com.nextcloud.photos.core.domain.upload.UploadNames
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.Upload
import com.nextcloud.photos.core.model.UploadError
import com.nextcloud.photos.core.model.UploadState
import com.nextcloud.photos.core.model.UploadSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** A file that was uploaded, as an album needs it (SPEC §7.24: files dropped onto an album are uploaded into it). */
data class UploadedMedia(
    val fileId: Long,
    /** Below the user's files root, for example /Photos/a.jpg. */
    val path: String,
    val mimeType: String,
    val size: Long,
    /** Epoch seconds; 0 when unknown. */
    val captureTime: Long,
    val etag: String?,
) {
    val name: String get() = path.substringAfterLast('/')
}

/**
 * A file of an import (SPEC §7.18.9): where it is, the folder it goes to, its capture time (epoch seconds).
 *
 * @param name the name on the server when it is not the source's own (a file inside a ZIP part, a staged copy)
 * @param staged the source is the app's own copy in the staging folder, deleted after the upload
 * @param actions what is done once it is on the server (library imports), see [ImportActions]
 */
data class ImportFile(
    val uri: String,
    val folder: String,
    val capturedAt: Long?,
    val name: String? = null,
    val staged: Boolean = false,
    val actions: ImportActions? = null,
)

/** Adds uploaded files to the album they were meant for (AL-4). */
fun interface UploadAlbums {
    suspend fun addUploaded(account: AccountId, albumId: Long, file: UploadedMedia)
}

/** Schedules the upload worker. */
fun interface UploadScheduler {
    fun schedule()
}

/** Uploads the user cancelled while they run; the runner stops them (SPEC §7.17). */
@Singleton
class UploadCancellations @Inject constructor() {
    private val ids = MutableStateFlow<Set<Long>>(emptySet())
    val requested: StateFlow<Set<Long>> = ids.asStateFlow()

    fun request(id: Long) = ids.update { it + id }

    fun done(id: Long) = ids.update { it - id }
}

/**
 * The manual upload queue (SPEC §7.17): photo picker, documents and the share sheet add files, [UploadWorker] sends
 * them, and the transfers view shows, cancels and retries them. Rows stay until the user clears finished uploads.
 */
@Singleton
class UploadQueue @Inject constructor(
    private val dao: UploadDao,
    private val sources: UploadSources,
    private val scheduler: UploadScheduler,
    private val features: ServerFeaturesRepository,
    private val cancellations: UploadCancellations,
    private val clock: Clock,
) {

    val uploads: Flow<List<Upload>> = dao.observeAll().map { rows -> rows.map(UploadEntity::toUpload) }

    val summary: Flow<UploadSummary> = uploads.map(UploadSummary::of).distinctUntilChanged()

    /** Where uploads of [account] go: the folder chosen last, else the Photos upload folder (iOS §7.17). */
    suspend fun destination(account: Account): String = dao.destination(account.id.value)
        ?: features.observeCurrent(account)?.photos?.uploadFolder
        ?: PhotosConfig.DEFAULT_FOLDER

    /**
     * Adds [uris] for [account] to the queue and starts the worker. Picker and document URIs are read where they are
     * (their permission is kept); [copy] copies them into the app first (shared files, whose permission ends with the
     * share). [albumId] adds the files to that album once uploaded (a drop onto an album, SPEC §7.24). Returns how many
     * files were added; unreadable ones are left out.
     */
    suspend fun enqueue(
        account: AccountId,
        uris: List<String>,
        folder: String,
        copy: Boolean,
        albumId: Long? = null,
    ): Int {
        val target = UploadNames.normalizeFolder(folder)
        dao.setDestination(UploadDestinationEntity(account.value, target))
        val now = clock.millis()
        val rows = uris.mapNotNull { uri ->
            runCatching { entity(account, uri, target, copy, now).copy(albumId = albumId) }
                .onFailure { PhotosLog.w(TAG, "Not uploading a file that cannot be read", it) }
                .getOrNull()
        }
        if (rows.isNotEmpty()) {
            dao.insert(rows)
            scheduler.schedule()
        }
        return rows.size
    }

    /**
     * Adds the files of a card import (SPEC §7.18.9) to the queue, each into its own folder, and starts the worker.
     * They are read where they are: the app keeps access to the card's folder (a persisted document tree), so the
     * files need no grant of their own and are not copied. The capture time is sent as the file's time. Returns how
     * many files were added.
     */
    suspend fun enqueueImport(account: AccountId, files: List<ImportFile>): Int {
        val now = clock.millis()
        val rows = files.mapNotNull { file ->
            runCatching {
                val row = entity(
                    account,
                    file.uri,
                    UploadNames.normalizeFolder(file.folder),
                    false,
                    now,
                    granted = true,
                    staged = file.staged,
                ).copy(importActions = file.actions?.encode())
                val named = file.name?.let { row.copy(name = UploadNames.sanitize(it)) } ?: row
                file.capturedAt?.let { named.copy(modifiedAt = it) } ?: named
            }.onFailure { PhotosLog.w(TAG, "Not importing a file that cannot be read", it) }.getOrNull()
        }
        if (rows.isNotEmpty()) {
            dao.insert(rows)
            scheduler.schedule()
        }
        return rows.size
    }

    @Suppress("LongParameterList")
    private suspend fun entity(
        account: AccountId,
        uri: String,
        folder: String,
        copy: Boolean,
        now: Long,
        granted: Boolean = false,
        staged: Boolean = false,
    ): UploadEntity {
        val info = sources.describe(uri) ?: throw SourceUnreadableException("No metadata")
        // Without a known size (some providers), the copy tells it.
        val keep = !staged && !copy && info.size >= 0 && (granted || sources.persist(uri))
        val source = if (keep || staged) uri else sources.stage(uri)
        val size = if (keep || info.size >= 0) info.size else sources.describe(source)?.size ?: 0
        return UploadEntity(
            accountId = account.value,
            sourceUri = source,
            staged = !keep,
            name = UploadNames.sanitize(info.name),
            mimeType = info.mimeType,
            size = size,
            modifiedAt = info.modifiedAt,
            folder = folder,
            state = UploadState.QUEUED.name,
            createdAt = now,
        )
    }

    /** Stops a queued or running upload; the worker removes what it sent of it. */
    suspend fun cancel(id: Long) {
        val row = dao.get(id)?.takeIf { !UploadState.valueOf(it.state).finished } ?: return
        dao.update(row.copy(state = UploadState.CANCELLED.name, finishedAt = clock.millis()))
        if (row.state == UploadState.RUNNING.name) {
            cancellations.request(id)
        } else {
            discard(row)
        }
    }

    suspend fun cancelAll() {
        dao.withStates(listOf(UploadState.QUEUED.name, UploadState.RUNNING.name)).forEach { cancel(it.id) }
    }

    /** "Try again" for failed uploads. */
    suspend fun retry(id: Long) {
        val row = dao.get(id)?.takeIf { it.state == UploadState.FAILED.name } ?: return
        dao.update(row.copy(state = UploadState.QUEUED.name, error = null, attempts = 0, finishedAt = null))
        scheduler.schedule()
    }

    suspend fun retryFailed() {
        dao.withStates(listOf(UploadState.FAILED.name)).forEach { retry(it.id) }
    }

    /** Removes finished uploads from the list (and the copies of failed shared files). */
    suspend fun clearFinished() {
        val finished = dao.withStates(UploadState.entries.filter { it.finished }.map { it.name })
        finished.filter { it.state == UploadState.FAILED.name }.forEach { sources.release(it.sourceUri, it.staged) }
        dao.delete(finished.map { it.id })
    }

    /** Frees the source of an upload that will not run any more. */
    private fun discard(row: UploadEntity) = sources.release(row.sourceUri, row.staged)

    private companion object {
        const val TAG = "UploadQueue"
    }
}

/** Removing an account drops its uploads (SPEC §4.3); a running one is stopped. */
class UploadCleanup @Inject constructor(
    private val dao: UploadDao,
    private val sources: UploadSources,
    private val cancellations: UploadCancellations,
) : AccountCleanup {
    override suspend fun cleanUp(accountId: AccountId) {
        dao.forAccount(accountId.value).forEach { row ->
            if (row.state == UploadState.RUNNING.name) {
                cancellations.request(row.id)
            } else {
                sources.release(row.sourceUri, row.staged)
            }
        }
        dao.deleteAccount(accountId.value)
        dao.deleteDestination(accountId.value)
    }
}

internal fun UploadEntity.toUpload() = Upload(
    id = id,
    accountId = AccountId(accountId),
    name = remotePath?.substringAfterLast('/') ?: name,
    mimeType = mimeType,
    size = size,
    uploadedBytes = uploadedBytes,
    state = UploadState.valueOf(state),
    folder = folder,
    remotePath = remotePath,
    error = error?.let { runCatching { UploadError.valueOf(it) }.getOrDefault(UploadError.OTHER) },
    createdAt = createdAt,
)
