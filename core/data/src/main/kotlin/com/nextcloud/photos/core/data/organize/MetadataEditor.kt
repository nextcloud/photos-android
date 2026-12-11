/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.organize

import androidx.room.withTransaction
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.media.Originals
import com.nextcloud.photos.core.data.outbox.MetadataChanges
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.database.library.MediaCaptureEntity
import com.nextcloud.photos.core.domain.organize.MetadataUndo
import com.nextcloud.photos.core.domain.organize.PhotoCapture
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.MetadataEdit
import com.nextcloud.photos.core.model.MetadataEditResult
import com.nextcloud.photos.core.model.MetadataEditing
import com.nextcloud.photos.core.model.MetadataProblem
import com.nextcloud.photos.core.network.FileOperations
import com.nextcloud.photos.core.network.NetworkException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Changes when and where photos were taken (SPEC §7.16 metadata editing and batch changes, as iOS
 * `applyMetadataEdits`, §16.4.2). On servers with metadata editing (Nextcloud 35+) through the outbox: optimistic,
 * offline-safe, a `PROPPATCH` per file. On older servers each photo is downloaded, its EXIF rewritten (JPEG, PNG,
 * WebP) and uploaded over the version the index knows (`If-Match`); the old version stays in the file's versions.
 * Only the user's own files they may change are changed; the result names the others with the reason, and carries
 * the edits that undo the change.
 */
@Singleton
class MetadataEditor(
    private val databases: LibraryDatabases,
    private val library: LibraryRepository,
    private val outbox: Outbox,
    private val features: ServerFeaturesRepository,
    private val credentials: AccountCredentialsProvider,
    private val files: FileOperations,
    private val download: suspend (Account, MediaItem) -> File,
    private val workDir: (Account) -> File,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    @Inject
    @Suppress("LongParameterList")
    constructor(
        databases: LibraryDatabases,
        library: LibraryRepository,
        outbox: Outbox,
        features: ServerFeaturesRepository,
        credentials: AccountCredentialsProvider,
        files: FileOperations,
        originals: Originals,
        storage: AccountStorage,
    ) : this(
        databases,
        library,
        outbox,
        features,
        credentials,
        files,
        { account, item -> originals.get(account, item) },
        { account -> File(storage.cacheDir(account.id), WORK_DIR) },
    )

    /** Whether this account's server keeps dates and places as metadata, or they have to go into the files. */
    suspend fun writesIntoFiles(account: Account): Boolean = features.observeCurrent(account)?.metadataEdit != true

    /** The photos with what the index knows about their capture (the EXIF read for their current version). */
    suspend fun photos(account: Account, fileIds: List<Long>): List<Pair<MediaItem, PhotoCapture>> {
        val items = library.items(account.id, fileIds)
        val captures = captures(account, items)
        return items.map {
            it to
                (captures[it.fileId]?.toPhoto(it) ?: PhotoCapture(it.fileId, it.captureTime, null, null))
        }
    }

    /** The camera names ("Nikon D700") of the photos whose EXIF the index has read, for the rename tab's `{camera}`. */
    suspend fun cameras(account: Account, fileIds: List<Long>): Map<Long, String> {
        val captures = captures(account, library.items(account.id, fileIds))
        return captures.mapNotNull { (id, capture) ->
            capture.camera?.camera?.takeIf(String::isNotBlank)?.let { id to it }
        }
            .toMap()
    }

    /** Why [item] can't be changed on this server, or null. */
    fun problem(item: MediaItem, account: Account, writesIntoFiles: Boolean): MetadataProblem? = when {
        !MetadataEditing.canEdit(item, account.userId) -> MetadataProblem.READ_ONLY

        writesIntoFiles && (item.kind != MediaKind.IMAGE || !MetadataRewriter.canRewrite(item.name)) ->
            MetadataProblem.UNSUPPORTED_FORMAT

        else -> null
    }

    /**
     * Applies [edits]; [onProgress] gets done and total while files are rewritten. Undo: [apply] the result's undo.
     */
    suspend fun apply(
        account: Account,
        edits: List<MetadataEdit>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): MetadataEditResult {
        val wanted = edits.filterNot { it.isEmpty }
        if (wanted.isEmpty()) return MetadataEditResult()
        val intoFiles = writesIntoFiles(account)
        val items = library.items(account.id, wanted.map { it.fileId }).associateBy { it.fileId }
        val captures = captures(account, items.values.toList())
        val problems = mutableListOf<Pair<String, MetadataProblem>>()
        val applicable = wanted.mapNotNull { edit ->
            val item = items[edit.fileId] ?: return@mapNotNull null
            val problem = problem(item, account, intoFiles)
            if (problem != null) {
                problems += item.name to problem
                null
            } else {
                Triple(edit, item, captures[item.fileId])
            }
        }
        val device = zone()
        val undo = applicable.associate { (edit, item, capture) ->
            edit.fileId to MetadataUndo.inverse(edit, item, capture?.toPhoto(item), device)
        }
        if (!intoFiles) {
            val changed = outbox.setMetadata(
                account.id,
                applicable.map { (edit, item, _) -> item to edit },
                captures,
            )
            onProgress(changed, changed)
            return MetadataEditResult(changed, problems, undo.values.toList())
        }
        val succeeded = rewriteAll(account, applicable.map { it.first to it.second }, problems, onProgress)
        return MetadataEditResult(
            changed = succeeded.size,
            problems = problems,
            undo = succeeded.mapNotNull { undo[it] },
            rewroteFiles = true,
        )
    }

    /** Into the files, three at a time; returns the file ids that changed. */
    private suspend fun rewriteAll(
        account: Account,
        changes: List<Pair<MetadataEdit, MediaItem>>,
        problems: MutableList<Pair<String, MetadataProblem>>,
        onProgress: (Int, Int) -> Unit,
    ): List<Long> {
        val done = AtomicInteger()
        val permits = Semaphore(CONCURRENT_REWRITES)
        val outcomes = coroutineScope {
            changes.map { (edit, item) ->
                async {
                    permits.withPermit {
                        rewrite(account, item, edit).also { onProgress(done.incrementAndGet(), changes.size) }
                    }
                }
            }.awaitAll()
        }
        return changes.zip(outcomes).mapNotNull { (change, problem) ->
            val item = change.second
            if (problem == null) {
                item.fileId
            } else {
                synchronized(problems) { problems += item.name to problem }
                null
            }
        }
    }

    /** One photo: download, rewrite a copy, upload over the version the index knows, update the index. */
    @Suppress("TooGenericExceptionCaught") // any failure is this photo's, reported in the result
    private suspend fun rewrite(account: Account, item: MediaItem, edit: MetadataEdit): MetadataProblem? {
        val dir = File(workDir(account), UUID.randomUUID().toString())
        return try {
            val original = download(account, item)
            val copy = withContext(Dispatchers.IO) {
                dir.mkdirs()
                File(dir, item.name).also { original.copyTo(it, overwrite = true) }
            }
            if (!withContext(Dispatchers.IO) { MetadataRewriter.rewrite(copy, edit) }) {
                return MetadataProblem.UNSUPPORTED_FORMAT
            }
            val etag = files.replace(
                credentials.credentials(account),
                item.path,
                copy,
                item.mimeType,
                ifMatch = item.etag,
                modifiedAt = item.modifiedTime,
            )
            val db = databases.get(account.id)
            db.withTransaction {
                // Without the new ETag the next sync brings it; until then the old version's rows are kept.
                val version = etag?.trim('"') ?: item.etag
                if (etag != null) db.metadataDao().setEtag(item.fileId, version)
                MetadataChanges.apply(db, edit, version, rewritten = true)
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: NetworkException) {
            PhotosLog.w(TAG, "Writing the metadata into ${item.fileId} failed", e)
            if (e.httpStatus == HTTP_PRECONDITION_FAILED) MetadataProblem.CHANGED_ON_SERVER else MetadataProblem.FAILED
        } catch (e: Exception) {
            PhotosLog.w(TAG, "Writing the metadata into ${item.fileId} failed", e)
            MetadataProblem.FAILED
        } finally {
            withContext(Dispatchers.IO) { dir.deleteRecursively() }
        }
    }

    private suspend fun captures(account: Account, items: List<MediaItem>): Map<Long, MediaCaptureEntity> {
        if (items.isEmpty()) return emptyMap()
        val etags = items.associate { it.fileId to it.etag }
        return databases.get(account.id).mediaCaptureDao().captures(items.map { it.fileId })
            .filter { etags[it.fileId] == it.etag }
            .associateBy { it.fileId }
    }

    private fun MediaCaptureEntity.toPhoto(item: MediaItem) =
        PhotoCapture(item.fileId, item.captureTime, localTime, captureOffset)

    private companion object {
        const val TAG = "MetadataEditor"
        const val WORK_DIR = "metadata-edit"
        const val CONCURRENT_REWRITES = 3
        const val HTTP_PRECONDITION_FAILED = 412
    }
}
