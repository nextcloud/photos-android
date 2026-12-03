/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.outbox

import androidx.room.withTransaction
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.database.library.OutboxEntity
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.FileOperations
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

/** What [Outbox.delete] queued, for Undo. */
data class PendingDelete(val account: AccountId, val operationIds: List<Long>)

/**
 * The outbox (SPEC §4.2, as iOS §5.4.5): writes are applied to the index at once and sent later by [OutboxWorker].
 * Connection problems retry with exponential backoff up to an hour; permanent failures undo the optimistic change.
 */
@Singleton
class Outbox @Inject constructor(
    private val databases: LibraryDatabases,
    private val credentials: AccountCredentialsProvider,
    private val files: FileOperations,
    private val scheduler: OutboxScheduler,
    private val clock: Clock,
) {
    fun pendingCount(account: AccountId): Flow<Int> = databases.get(account).outboxDao().observePendingCount()

    suspend fun setFavorite(account: AccountId, fileIds: List<Long>, favorite: Boolean) {
        val db = databases.get(account)
        val now = clock.millis()
        db.withTransaction {
            val rows = db.mediaDao().getAll(fileIds)
            db.mediaDao().setFavorite(rows.map { it.fileId }, favorite)
            rows.forEach { row ->
                db.outboxDao().upsert(
                    entity(row.fileId, row.etag, OutboxOperation.Favorite(row.path, favorite), now, now),
                )
            }
        }
        scheduler.schedule(delayMillis = 0)
    }

    /**
     * Removes the photos from the library now and moves them to the server's trash after [UNDO_WINDOW_MS], so Undo
     * within that time never touches the server.
     */
    suspend fun delete(account: AccountId, fileIds: List<Long>): PendingDelete {
        val db = databases.get(account)
        val now = clock.millis()
        val ids = db.withTransaction {
            val rows = db.mediaDao().getAll(fileIds)
            db.mediaDao().delete(rows.map { it.fileId })
            rows.map { row ->
                db.outboxDao().upsert(
                    entity(
                        row.fileId,
                        row.etag,
                        OutboxOperation.Delete(row.path, row.etag, row),
                        now,
                        now + UNDO_WINDOW_MS,
                    ),
                )
            }
        }
        scheduler.schedule(delayMillis = UNDO_WINDOW_MS)
        return PendingDelete(account, ids)
    }

    /** Undo of [delete]: the photos come back unless a delete was already sent. Returns how many came back. */
    suspend fun undo(pending: PendingDelete): Int {
        val db = databases.get(pending.account)
        return db.withTransaction {
            pending.operationIds.count { id ->
                val entity = db.outboxDao().get(id)?.takeIf { it.state == QUEUED } ?: return@count false
                val operation = json.decodeFromString(
                    OutboxOperation.serializer(),
                    entity.payload,
                ) as OutboxOperation.Delete
                db.outboxDao().delete(id)
                db.mediaDao().upsert(listOf(operation.row))
                true
            }
        }
    }

    /** Sends what is due for [account]; returns when the next operation is due (epoch millis) or null. */
    suspend fun run(account: Account): Long? {
        val db = databases.get(account.id)
        val dao = db.outboxDao()
        val credentials = credentials.credentials(account)
        for (entity in dao.due(clock.millis(), BATCH)) {
            // Never two operations for one file at the same time: earlier ones go first.
            val fileId = entity.fileId
            if (fileId != null && dao.earlierFor(fileId, entity.id) > 0) continue
            val operation = json.decodeFromString(OutboxOperation.serializer(), entity.payload)
            val error = runCatching { send(operation, credentials) }.exceptionOrNull()
            when {
                error == null || isDone(operation, error) -> dao.delete(entity.id)

                isTransient(
                    error,
                ) -> dao.upsert(entity.copy(attempts = entity.attempts + 1, nextAttemptAt = backoff(entity.attempts)))

                else -> {
                    PhotosLog.w(TAG, "Operation ${entity.kind} failed for good", error)
                    revert(account.id, entity.fileId, operation)
                    dao.delete(entity.id)
                }
            }
        }
        return dao.nextAttemptAt()
    }

    private suspend fun send(operation: OutboxOperation, credentials: ClientCredentials) = when (operation) {
        is OutboxOperation.Favorite -> files.setFavorite(credentials, operation.path, operation.favorite)
        is OutboxOperation.Delete -> files.delete(credentials, operation.path, operation.etag)
    }

    /** A delete of a file that is gone already succeeded. */
    private fun isDone(operation: OutboxOperation, error: Throwable) =
        operation is OutboxOperation.Delete && (error as? NetworkException)?.httpStatus == HTTP_NOT_FOUND

    private fun isTransient(error: Throwable): Boolean {
        val network = error as? NetworkException ?: return true
        val status = network.httpStatus
        return network.failure == NetworkFailure.UNREACHABLE ||
            network.failure == NetworkFailure.MAINTENANCE ||
            status == HTTP_LOCKED || status == HTTP_TOO_MANY || (status != null && status >= HTTP_SERVER_ERROR)
    }

    /** Undo the optimistic change; the next sync fixes anything else. */
    private suspend fun revert(account: AccountId, fileId: Long?, operation: OutboxOperation) {
        val dao = databases.get(account).mediaDao()
        when (operation) {
            is OutboxOperation.Favorite -> fileId?.let { dao.setFavorite(listOf(it), !operation.favorite) }
            is OutboxOperation.Delete -> dao.upsert(listOf(operation.row))
        }
    }

    private fun backoff(attempts: Int): Long =
        clock.millis() + min(MAX_BACKOFF_MS, FIRST_BACKOFF_MS shl min(attempts, MAX_SHIFT))

    private fun entity(fileId: Long, etag: String, operation: OutboxOperation, now: Long, due: Long) = OutboxEntity(
        kind = operation::class.simpleName.orEmpty(),
        payload = json.encodeToString(OutboxOperation.serializer(), operation),
        fileId = fileId,
        etag = etag,
        state = QUEUED,
        createdAt = now,
        nextAttemptAt = due,
    )

    companion object {
        /** How long the Undo snackbar keeps a delete local. */
        const val UNDO_WINDOW_MS = 8_000L
        private const val TAG = "Outbox"
        private const val QUEUED = "QUEUED"
        private const val BATCH = 50
        private const val FIRST_BACKOFF_MS = 15_000L
        private const val MAX_BACKOFF_MS = 60 * 60 * 1000L
        private const val MAX_SHIFT = 8
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_LOCKED = 423
        private const val HTTP_TOO_MANY = 429
        private const val HTTP_SERVER_ERROR = 500
        private val json = Json { ignoreUnknownKeys = true }
    }
}
