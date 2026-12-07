/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.upload.ChunkSession
import com.nextcloud.photos.core.data.upload.UploadOutcome
import com.nextcloud.photos.core.data.upload.UploadSources
import com.nextcloud.photos.core.data.upload.Uploader
import com.nextcloud.photos.core.data.upload.sendChunks
import com.nextcloud.photos.core.domain.backup.BackupStateMachine
import com.nextcloud.photos.core.domain.backup.UploadDestination
import com.nextcloud.photos.core.domain.upload.ChunkPlan
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.UploadError
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.upload.UploadContent
import com.nextcloud.photos.core.network.upload.UploadService
import com.nextcloud.photos.core.network.upload.UploadedFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

/** How the upload of one ledger row ended. */
sealed interface BackupUploadOutcome {
    /** Uploaded to [path]: the row is `UPLOADED`. */
    data class Uploaded(val path: String) : BackupUploadOutcome

    /** The server had it at the destination after all (layer 5): the row is `MATCHED`. */
    data object Matched : BackupUploadOutcome

    /** The file changed or went away on the device: the row waits for the next pass to look at it again. */
    data object Changed : BackupUploadOutcome

    /** Failed for good: the row is `FAILED` with [error], until the user tries again. */
    data class Failed(val error: UploadError) : BackupUploadOutcome

    /** A connection or server problem: the row waits again ([attemptsLeft] > 0) or is `FAILED`. */
    data class Retry(val cause: Throwable, val attemptsLeft: Boolean) : BackupUploadOutcome
}

/**
 * Uploads one file of the backup ledger (SPEC §7.18.5) and records the result in the ledger:
 *
 * 1. checks that the file is still as the ledger knows it (MediaStore size and modification time);
 * 2. asks duplicate protection's layer 5 right before the upload ([BackupReconciler.destination]): a file at the
 *    destination with the same size is recorded as `MATCHED`, another one gives the Files app's " (2)" name;
 * 3. uploads with `If-None-Match: *` (never overwrites; a 412 asks layer 5 again), `X-OC-MTime` and `X-OC-CTime` as
 *    the Files app sends them; above 10 MB in chunks whose upload id is stored in the row first, so a later attempt
 *    (after a lost connection or the process died) sends only the chunks the server does not have.
 */
@Suppress("LongParameterList") // the ledger, the device and the server
class BackupUploader(
    private val databases: LibraryDatabases,
    private val reconciler: BackupReconciler,
    private val media: DeviceMediaSource,
    private val sources: UploadSources,
    private val service: UploadService,
    private val credentials: AccountCredentialsProvider,
    private val clock: BackupClock,
    private val newUploadId: () -> String,
) {
    @Inject
    constructor(
        databases: LibraryDatabases,
        reconciler: BackupReconciler,
        media: DeviceMediaSource,
        sources: UploadSources,
        service: UploadService,
        credentials: AccountCredentialsProvider,
        clock: BackupClock,
    ) : this(databases, reconciler, media, sources, service, credentials, clock, {
        "photos-backup-" + UUID.randomUUID()
    })

    /**
     * @param onBytes bytes of this file the server has so far
     */
    suspend fun upload(account: Account, row: BackupLedgerItem, onBytes: (Long) -> Unit): BackupUploadOutcome {
        val dao = databases.get(account.id).backupLedgerDao()
        var current = row.copy(
            state = BackupStateMachine.move(row.state, BackupState.UPLOADING),
            updatedAt = clock.now(),
        )
        dao.apply(listOf(current.toEntity()), emptyList())
        var finished = false
        try {
            val outcome = try {
                attempt(account, current, onBytes) { current = it }
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                when (val classified = Uploader.classify(e)) {
                    is UploadOutcome.Failed -> BackupUploadOutcome.Failed(classified.error)
                    else -> BackupUploadOutcome.Retry(e, attemptsLeft = current.attempts + 1 < MAX_ATTEMPTS)
                }
            }
            withContext(NonCancellable) { record(account, current, outcome) }
            finished = true
            return outcome
        } finally {
            if (!finished) {
                // Paused, cancelled or stopped by the system: the row waits again, its chunks stay for the resume.
                withContext(NonCancellable) {
                    runCatching { requeue(account, current.rowId) }
                        .onFailure { PhotosLog.w(TAG, "Could not put an interrupted upload back", it) }
                }
            }
        }
    }

    private suspend fun attempt(
        account: Account,
        start: BackupLedgerItem,
        onBytes: (Long) -> Unit,
        update: (BackupLedgerItem) -> Unit,
    ): BackupUploadOutcome {
        val id = start.mediaStoreId ?: return BackupUploadOutcome.Changed
        val now = media.read(start.volume, listOf(id))
            ?: return BackupUploadOutcome.Retry(IllegalStateException("MediaStore not readable"), attemptsLeft = true)
        val device = now.singleOrNull()
        if (device == null || device.size != start.size || device.dateModified != start.dateModified) {
            return BackupUploadOutcome.Changed
        }
        val transfer = Transfer(
            account = account,
            client = credentials.credentials(account),
            content = sources.content(media.uploadUri(start.volume, id, start.video), start.size),
            times = media.fileTimes(start.volume, id, start.video, start.dateModified),
            start = start,
            onBytes = onBytes,
            update = update,
        )
        return transfer.run()
    }

    /** The upload of one file to the destination layer 5 gives, asked again when the name was taken meanwhile. */
    @Suppress("LongParameterList")
    private inner class Transfer(
        val account: Account,
        val client: ClientCredentials,
        val content: UploadContent,
        val times: FileTimes,
        start: BackupLedgerItem,
        val onBytes: (Long) -> Unit,
        val update: (BackupLedgerItem) -> Unit,
    ) {
        private var row = start
        private var session: ChunkSession? = null
        private var createdFolder = false

        suspend fun run(): BackupUploadOutcome {
            repeat(MAX_DESTINATION_LOOKS) {
                // Layer 5 of duplicate protection, right before the upload (SPEC §7.18.4).
                val path = when (val destination = reconciler.destination(account, row.rowId)) {
                    is UploadDestination.Free -> destination.path
                    else -> return notUploaded(destination)
                }
                send(path)?.let { return it }
            }
            return BackupUploadOutcome.Retry(IllegalStateException("Destination keeps changing"), attemptsLeft = true)
        }

        private suspend fun notUploaded(destination: UploadDestination?): BackupUploadOutcome = when (destination) {
            is UploadDestination.Exists -> {
                session?.let { runCatching { service.cancelChunked(client, it.uploadId) } }
                BackupUploadOutcome.Matched
            }

            UploadDestination.NoFreeName -> BackupUploadOutcome.Failed(UploadError.REJECTED)

            else -> BackupUploadOutcome.Changed
        }

        /** Uploads to [path]; null when the name was taken meanwhile and layer 5 has to look again. */
        private suspend fun send(path: String): BackupUploadOutcome? {
            if (ChunkPlan.isChunked(row.size) && session == null) session = sendChunks(path)
            return try {
                val current = session
                val file = if (current != null) {
                    service.assemble(client, current.uploadId, path, content.length, times.modified, times.created)
                } else {
                    service.put(client, path, content, times.modified, times.created, onBytes)
                }
                row = row.copy(remotePath = path, remoteFileId = file.fileId, remoteEtag = file.etag)
                update(row)
                BackupUploadOutcome.Uploaded(path)
            } catch (e: NetworkException) {
                when {
                    // Taken meanwhile: layer 5 looks again.
                    e.httpStatus == HTTP_PRECONDITION_FAILED -> null

                    // The folder is missing on a server without X-NC-WebDAV-Auto-Mkcol (before Nextcloud 33).
                    e.httpStatus == HTTP_CONFLICT && !createdFolder -> {
                        createdFolder = true
                        service.createFolder(client, path.parentFolder())
                        null
                    }

                    else -> throw e
                }
            }
        }

        /** Sends the chunks (resuming the row's chunked upload) for the row's planned path. */
        private suspend fun sendChunks(path: String): ChunkSession {
            val target = row.remotePath ?: path
            val previous = row.chunkUploadId?.let { ChunkSession(it, row.chunkSize ?: ChunkPlan.chunkSize(row.size)) }
            return service.sendChunks(
                credentials = client,
                previous = previous,
                folder = target.parentFolder(),
                target = target,
                content = content,
                newUploadId = newUploadId,
                onStart = {
                    row = row.copy(chunkUploadId = it.uploadId, chunkSize = it.chunkSize, uploadedBytes = 0)
                    update(row)
                    databases.get(account.id).backupLedgerDao().apply(listOf(row.toEntity()), emptyList())
                },
                onBytes = {
                    row = row.copy(uploadedBytes = it)
                    update(row)
                    onBytes(it)
                },
            )
        }
    }

    private suspend fun record(account: Account, row: BackupLedgerItem, outcome: BackupUploadOutcome) {
        val dao = databases.get(account.id).backupLedgerDao()
        val stored = dao.byIds(listOf(row.rowId)).singleOrNull()?.toModel() ?: return
        val now = clock.now()
        val changed = when (outcome) {
            is BackupUploadOutcome.Uploaded -> stored.copy(
                state = BackupStateMachine.move(stored.state, BackupState.UPLOADED),
                remotePath = outcome.path,
                remoteFileId = row.remoteFileId,
                remoteEtag = row.remoteEtag,
                matchedBy = null,
                lastError = null,
            ).withoutChunks()

            // Layer 5 recorded the match already.
            BackupUploadOutcome.Matched -> stored.withoutChunks().takeIf { stored.chunkUploadId != null }

            BackupUploadOutcome.Changed -> if (stored.state == BackupState.UPLOADING) {
                stored.copy(state = BackupState.PENDING).withoutChunks()
            } else {
                null
            }

            // Not the file's fault: it waits, and the run stops until the login or the space is back.
            is BackupUploadOutcome.Failed if outcome.error in ACCOUNT_ERRORS -> stored.copy(
                state = BackupState.QUEUED,
                lastError = outcome.error.name,
                chunkUploadId = row.chunkUploadId,
                chunkSize = row.chunkSize,
                uploadedBytes = row.uploadedBytes,
            )

            is BackupUploadOutcome.Failed -> stored.copy(
                state = BackupStateMachine.move(stored.state, BackupState.FAILED),
                attempts = stored.attempts + 1,
                lastError = outcome.error.name,
            ).withoutChunks()

            is BackupUploadOutcome.Retry -> stored.copy(
                state = if (outcome.attemptsLeft) BackupState.QUEUED else BackupState.FAILED,
                attempts = stored.attempts + 1,
                lastError = if (outcome.attemptsLeft) RETRYING else UploadError.OTHER.name,
                chunkUploadId = row.chunkUploadId,
                chunkSize = row.chunkSize,
                uploadedBytes = row.uploadedBytes,
            )
        }
        changed?.let { dao.apply(listOf(it.copy(updatedAt = now).toEntity()), emptyList()) }
        if (outcome is BackupUploadOutcome.Failed || outcome is BackupUploadOutcome.Retry) {
            PhotosLog.w(TAG, "Backup upload did not succeed: $outcome")
        }
    }

    private suspend fun requeue(account: Account, rowId: Long) {
        val dao = databases.get(account.id).backupLedgerDao()
        val stored = dao.byIds(listOf(rowId)).singleOrNull()?.toModel() ?: return
        if (stored.state == BackupState.UPLOADING) {
            dao.apply(listOf(stored.copy(state = BackupState.QUEUED, updatedAt = clock.now()).toEntity()), emptyList())
        }
    }

    private fun BackupLedgerItem.withoutChunks() = copy(chunkUploadId = null, chunkSize = null, uploadedBytes = 0)

    private fun String.parentFolder() = substringBeforeLast('/').ifEmpty { "/" }

    companion object {
        private const val TAG = "BackupUploader"

        /** Attempts per file before it is `FAILED` (as the manual uploads, SPEC §7.17). */
        const val MAX_ATTEMPTS = 10

        /** `lastError` of a file that waits for another attempt. */
        const val RETRYING = "RETRYING"

        /** Failures of the account, not of the file: every upload would fail the same way. */
        val ACCOUNT_ERRORS = setOf(UploadError.UNAUTHORIZED, UploadError.QUOTA)
        private const val MAX_DESTINATION_LOOKS = 5
        private const val HTTP_CONFLICT = 409
        private const val HTTP_PRECONDITION_FAILED = 412
    }
}
