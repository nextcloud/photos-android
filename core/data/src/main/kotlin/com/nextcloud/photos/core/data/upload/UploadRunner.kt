/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.upload

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.database.uploads.UploadDao
import com.nextcloud.photos.core.database.uploads.UploadEntity
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.UploadError
import com.nextcloud.photos.core.model.UploadState
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.upload.UploadService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Clock
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/** Brings uploaded files into an account's library index, so they show up without waiting for the next sync. */
fun interface UploadedFilesRefresher {
    suspend fun refresh(account: Account)
}

/**
 * Sends the queue (SPEC §7.17): one file after another, oldest first, all accounts. Uploads left running by a process
 * that died start again (chunked ones resume). Connection problems put the file back in the queue; the worker then
 * asks WorkManager to retry with backoff, up to [MAX_ATTEMPTS] times per file.
 */
@Singleton
@Suppress("LongParameterList") // injected collaborators
class UploadRunner @Inject constructor(
    private val dao: UploadDao,
    private val accounts: AccountRepository,
    private val credentials: AccountCredentialsProvider,
    private val uploader: Uploader,
    private val service: UploadService,
    private val sources: UploadSources,
    private val cancellations: UploadCancellations,
    private val refresher: UploadedFilesRefresher,
    private val albums: UploadAlbums,
    private val imports: UploadImportActions,
    private val clock: Clock,
) {
    /** Runs until the queue is empty; true when some files wait for a retry. */
    suspend fun run(): Boolean {
        dao.moveState(UploadState.RUNNING.name, UploadState.QUEUED.name)
        val retryLater = mutableListOf<Long>()
        val refreshes = Refreshes()
        while (true) {
            val next = dao.next(UploadState.QUEUED.name, retryLater) ?: break
            val account = accounts.get(AccountId(next.accountId))
            when (if (account == null) dropOrphan(next) else upload(account, next)) {
                Result.RETRY -> retryLater += next.id
                Result.DONE -> account?.let { refreshes.uploaded(it) }
                Result.OTHER -> Unit
            }
        }
        refreshes.pending.mapNotNull { accounts.get(it) }.forEach { refresh(it) }
        return retryLater.isNotEmpty()
    }

    /** The first files appear in the library at once, the rest at most every few seconds and at the end. */
    private inner class Refreshes {
        val pending = mutableSetOf<AccountId>()
        private var last = 0L

        suspend fun uploaded(account: Account) {
            if (clock.millis() - last >= REFRESH_EVERY_MS) {
                refresh(account)
                last = clock.millis()
                pending -= account.id
            } else {
                pending += account.id
            }
        }
    }

    private enum class Result { DONE, RETRY, OTHER }

    /** The account was removed meanwhile. */
    private suspend fun dropOrphan(row: UploadEntity): Result {
        dao.delete(listOf(row.id))
        sources.release(row.sourceUri, row.staged)
        return Result.OTHER
    }

    private suspend fun upload(account: Account, queued: UploadEntity): Result {
        var row = queued.copy(state = UploadState.RUNNING.name)
        dao.update(row)
        val bytes = AtomicLong(row.uploadedBytes)
        val outcome = coroutineScope {
            val progress = launch {
                while (isActive) {
                    delay(PROGRESS_EVERY_MS)
                    dao.setProgress(row.id, bytes.get())
                }
            }
            val work = async {
                try {
                    val content = sources.content(row.sourceUri, row.size)
                    content.open(0).close() // fails here when the file is gone or no longer readable
                    uploader.upload(row, credentials.credentials(account), content, save = { changed ->
                        row = changed
                        dao.update(changed.copy(uploadedBytes = bytes.get()))
                    }, onBytes = bytes::set)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: NetworkException) {
                    Uploader.classify(e)
                } catch (e: SourceUnreadableException) {
                    Uploader.classify(e)
                }
            }
            val watcher = launch {
                cancellations.requested.first { row.id in it }
                work.cancel()
            }
            try {
                work.await()
            } catch (e: CancellationException) {
                if (!isActive) throw e
                null // cancelled by the user
            } finally {
                watcher.cancel()
                progress.cancel()
            }
        }
        return withContext(NonCancellable) { finish(row.copy(uploadedBytes = bytes.get()), outcome) }
    }

    private suspend fun finish(row: UploadEntity, outcome: UploadOutcome?): Result {
        val now = clock.millis()
        return when (outcome) {
            null -> {
                cancellations.done(row.id)
                // Removes the chunks the server got so far.
                row.chunkUploadId?.let { id ->
                    accounts.get(AccountId(row.accountId))?.let { account ->
                        runCatching { service.cancelChunked(credentials.credentials(account), id) }
                    }
                }
                sources.release(row.sourceUri, row.staged)
                dao.update(row.copy(state = UploadState.CANCELLED.name, finishedAt = now))
                Result.OTHER
            }

            is UploadOutcome.Done -> {
                sources.release(row.sourceUri, row.staged)
                dao.update(
                    row.copy(
                        state = UploadState.DONE.name,
                        uploadedBytes = row.size,
                        remotePath = outcome.remotePath,
                        fileId = outcome.fileId,
                        chunkUploadId = null,
                        error = null,
                        finishedAt = now,
                    ),
                )
                row.albumId?.let { addToAlbum(row, it, outcome) }
                ImportActions.decode(row.importActions)?.let { afterImport(row, it, outcome) }
                Result.DONE
            }

            is UploadOutcome.Failed -> {
                PhotosLog.w(TAG, "Upload failed: ${outcome.error}")
                dao.update(row.copy(state = UploadState.FAILED.name, error = outcome.error.name, finishedAt = now))
                Result.OTHER
            }

            is UploadOutcome.Retry -> {
                val attempts = row.attempts + 1
                PhotosLog.w(TAG, "Upload attempt $attempts failed", outcome.cause)
                if (attempts >= MAX_ATTEMPTS) {
                    dao.update(
                        row.copy(
                            state = UploadState.FAILED.name,
                            attempts = attempts,
                            error = UploadError.OTHER.name,
                            finishedAt = now,
                        ),
                    )
                    Result.OTHER
                } else {
                    dao.update(row.copy(state = UploadState.QUEUED.name, attempts = attempts))
                    Result.RETRY
                }
            }
        }
    }

    /** A file dropped onto an album goes into it once it is on the server (SPEC §7.24, AL-4). */
    private suspend fun addToAlbum(row: UploadEntity, albumId: Long, outcome: UploadOutcome.Done) {
        val fileId = outcome.fileId
        if (fileId == null) {
            PhotosLog.w(TAG, "Uploaded file has no id; not added to the album")
            return
        }
        val file = UploadedMedia(
            fileId = fileId,
            path = outcome.remotePath,
            mimeType = row.mimeType,
            size = row.size,
            captureTime = row.modifiedAt,
            etag = outcome.etag,
        )
        runCatching { albums.addUploaded(AccountId(row.accountId), albumId, file) }
            .onFailure { PhotosLog.w(TAG, "Adding an upload to its album failed", it) }
    }

    /** A file of a library import gets the export's favourite, caption, position and albums (SPEC §7.18.9). */
    private suspend fun afterImport(row: UploadEntity, actions: ImportActions, outcome: UploadOutcome.Done) {
        val fileId = outcome.fileId ?: return PhotosLog.w(TAG, "Uploaded file has no id; import details left out")
        val file = UploadedMedia(fileId, outcome.remotePath, row.mimeType, row.size, row.modifiedAt, outcome.etag)
        runCatching { imports.afterUpload(AccountId(row.accountId), actions, file) }
            .onFailure { PhotosLog.w(TAG, "Applying an import's details failed", it) }
    }

    private suspend fun refresh(account: Account) {
        runCatching { refresher.refresh(account) }.onFailure { PhotosLog.w(TAG, "Library refresh failed", it) }
    }

    companion object {
        const val MAX_ATTEMPTS = 10
        private const val TAG = "UploadRunner"
        private const val PROGRESS_EVERY_MS = 500L
        private const val REFRESH_EVERY_MS = 10_000L
    }
}
