/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.database.library.BackupLedgerDao
import com.nextcloud.photos.core.domain.backup.AutoUploadCaptureTime
import com.nextcloud.photos.core.domain.backup.BackupMatcher
import com.nextcloud.photos.core.domain.backup.BackupStateMachine
import com.nextcloud.photos.core.domain.backup.LedgerPlanner
import com.nextcloud.photos.core.domain.backup.LedgerScope
import com.nextcloud.photos.core.domain.backup.MatchProposal
import com.nextcloud.photos.core.domain.backup.ServerChecksums
import com.nextcloud.photos.core.domain.backup.UploadDestination
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupMatch
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.DateSubfolders
import com.nextcloud.photos.core.model.DeviceMedia
import com.nextcloud.photos.core.model.FilenameRules
import com.nextcloud.photos.core.model.ServerMediaFile
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.backup.BackupLookupService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ReconcileOutcome {
    /** Backup is off for the account, or MDM turned it off: nothing was looked at. */
    data object NotWanted : ReconcileOutcome

    /** The server could not be asked; the rows of the batch wait again. What earlier batches decided is kept. */
    data class Failed(val error: NetworkException, val matched: Map<BackupMatch, Int>, val queued: Int) :
        ReconcileOutcome

    /**
     * @param matched files already on the server, per layer
     * @param queued files the server does not have: they wait for their upload
     */
    data class Done(val matched: Map<BackupMatch, Int>, val queued: Int) : ReconcileOutcome
}

/**
 * Duplicate protection (SPEC §7.18.4, as iOS §7.18.4): decides for each file of the ledger that is not decided yet
 * ([BackupState.PENDING]) whether the server has it already ([BackupState.MATCHED], with [BackupMatch]) or it has to
 * be uploaded ([BackupState.QUEUED]). Layers, in this order:
 *
 * 1. the own ledger: another row on the server with the same bytes;
 * 2. the Files app's auto upload: Files' database is private, so its folder on the server (`/InstantUpload/<folder>`,
 *    found by [FilesAutoUploadDetector]) is looked at, at the path the Files app gives this file (its date layout,
 *    its " (2)" names);
 * 3. the own Files-compatible remote path with the same size;
 * 4. a time SEARCH over the whole home: same capture or modification time and the same size, or a whole-hours shift
 *    with the same name; a server checksum (`oc:checksums`), where there is one, has the last word;
 * 5. right before an upload, [destination]: what is at the path now (and the upload's `If-None-Match: *`).
 *
 * It only reads from the server and never uploads; a re-run never takes a matched file back. Batches of [BATCH] files
 * in the order of their modification time, so one SEARCH covers a batch.
 */
@Suppress("LongParameterList") // the device, the ledger and the server sources of the five layers
@Singleton
class BackupReconciler @Inject constructor(
    private val databases: LibraryDatabases,
    private val store: BackupSettingsStore,
    private val features: ServerFeaturesRepository,
    private val managed: ManagedConfigurationRepository,
    private val credentials: AccountCredentialsProvider,
    private val lookup: BackupLookupService,
    private val filesApp: FilesAutoUploadDetector,
    private val hashes: LocalHashes,
    private val media: DeviceMediaSource,
    private val lock: BackupPassLock,
    private val clock: BackupClock,
) {
    suspend fun reconcile(account: Account): ReconcileOutcome = lock.mutex.withLock {
        withContext(Dispatchers.IO) { pass(account) }
    }

    /**
     * Layer 5 for the upload of the ledger row [rowId]: what is at its remote path now. [UploadDestination.Exists]
     * records the row as [BackupMatch.DESTINATION]; the uploader uploads to [UploadDestination.Free] with
     * `If-None-Match: *` and asks again on 412.
     */
    suspend fun destination(account: Account, rowId: Long): UploadDestination? = lock.mutex.withLock {
        withContext(Dispatchers.IO) {
            val dao = databases.get(account.id).backupLedgerDao()
            val item = dao.byIds(listOf(rowId)).singleOrNull()?.toModel() ?: return@withContext null
            val path = item.remotePath ?: return@withContext null
            val files = lookup.folder(credentials.credentials(account), path.substringBeforeLast('/')).orEmpty()
            val destination = UploadDestination.of(item, path, files)
            if (destination is UploadDestination.Exists &&
                BackupStateMachine.canMove(item.state, BackupState.MATCHED)
            ) {
                val matched = item.matched(destination.file, BackupMatch.DESTINATION, clock.now())
                dao.apply(listOf(matched.toEntity()), emptyList())
            }
            destination
        }
    }

    private suspend fun pass(account: Account): ReconcileOutcome {
        val settings = store.current(account.id)
        if (!settings.wanted || managed.current().disableBackup) return ReconcileOutcome.NotWanted
        val serverFeatures = features.observe(account.id).first()
        val dao = databases.get(account.id).backupLedgerDao()
        val folders = LedgerScope.enabledFolders(settings)
        val pass = Pass(
            account = account,
            dao = dao,
            folders = folders,
            planner = LedgerPlanner(
                LedgerScope(
                    folders = folders,
                    uploadExisting = settings.uploadExisting,
                    rules = serverFeatures?.filenameRules ?: FilenameRules(),
                    serverMajorVersion = serverFeatures?.version?.major,
                ),
            ),
        )
        var afterModified = Long.MIN_VALUE
        var afterId = 0L
        while (true) {
            val batch = dao.undecided(afterModified, afterId, BATCH).map { it.toModel() }
            if (batch.isEmpty()) break
            try {
                pass.batch(batch)
            } catch (e: NetworkException) {
                PhotosLog.w(TAG, "Server not reachable for duplicate protection", e)
                pass.release(batch)
                return ReconcileOutcome.Failed(e, pass.matched, pass.queued)
            }
            afterModified = batch.last().dateModified
            afterId = batch.last().rowId
        }
        PhotosLog.i(TAG, "Matched ${pass.matched}, queued ${pass.queued}")
        return ReconcileOutcome.Done(pass.matched, pass.queued)
    }

    private inner class Pass(
        val account: Account,
        val dao: BackupLedgerDao,
        val folders: List<BackupFolder>,
        val planner: LedgerPlanner,
    ) {
        val matched = LinkedHashMap<BackupMatch, Int>()
        var queued = 0
        private var clientCredentials: ClientCredentials? = null
        private var filesFolders: Map<String, FilesAutoUploadFolder>? = null
        private val listings = HashMap<String, List<ServerMediaFile>>()

        suspend fun credentials(): ClientCredentials =
            clientCredentials ?: credentials.credentials(account).also { clientCredentials = it }

        suspend fun batch(batch: List<BackupLedgerItem>) {
            val now = clock.now()
            dao.apply(
                batch.filter {
                    it.state != BackupState.RECONCILING
                }.map { it.reconciling(now).toEntity() },
                emptyList(),
            )
            val decided = HashMap<Long, Decision>()
            // Layer 1: the own ledger.
            val onServer = dao.onServerWithSizes(batch.map { it.size }.distinct()).map { it.toModel() }
            for (item in batch) {
                BackupMatcher.ownUpload(item, onServer)?.let { decided[item.rowId] = Decision.Own(it) }
            }
            // Layers 2 and 3: the Files app's path and the own path.
            for (item in batch.filter { it.rowId !in decided }) {
                atKnownPath(item)?.let { decided[item.rowId] = it }
            }
            // Layer 4: the server by time, one SEARCH per stretch of time.
            val rest = batch.filter { it.rowId !in decided }
            if (rest.isNotEmpty()) {
                val candidates = searchAround(rest)
                for (item in rest) {
                    byTime(item, candidates)?.let { decided[item.rowId] = it }
                }
            }
            record(batch, decided)
        }

        /** Puts the rows of an interrupted batch back to waiting. */
        suspend fun release(batch: List<BackupLedgerItem>) {
            val now = clock.now()
            val current = dao.byIds(batch.map { it.rowId }).map { it.toModel() }
            dao.apply(
                current.filter { it.state == BackupState.RECONCILING }
                    .map { it.copy(state = BackupState.PENDING, updatedAt = now).toEntity() },
                emptyList(),
            )
        }

        private suspend fun atKnownPath(item: BackupLedgerItem): Decision? {
            val folder = folders.firstOrNull { it.relativePath.equals(item.folder, ignoreCase = true) }
            filesAppPath(item, folder)?.let { path ->
                matchAt(item, path)?.let { return Decision.Server(it, BackupMatch.FILES_APP) }
            }
            val own = item.remotePath ?: return null
            return matchAt(item, own)?.let { Decision.Server(it, BackupMatch.REMOTE_PATH) }
        }

        /** The path the Files app's auto upload gives this file, when its folder for the device folder is there. */
        private suspend fun filesAppPath(item: BackupLedgerItem, folder: BackupFolder?): String? {
            folder ?: return null
            val found = filesFolders ?: filesApp.detect(account, folders.map { it.name })
                .associateBy { it.name }.also { filesFolders = it }
            val files = found[folder.name] ?: return null
            val asFiles = folder.copy(remotePath = files.remotePath, dateSubfolders = files.dateSubfolders)
            val exif = if (asFiles.dateSubfolders != DateSubfolders.NONE && item.exifDateTime == null &&
                AutoUploadCaptureTime.readsExif(item.displayName)
            ) {
                item.mediaStoreId?.let { media.exifDateTime(item.toDeviceMedia(it)) }
            } else {
                null
            }
            return planner.remotePath(item.copy(exifDateTime = exif ?: item.exifDateTime), asFiles)
        }

        private suspend fun matchAt(item: BackupLedgerItem, path: String): ServerMediaFile? {
            val folder = path.substringBeforeLast('/').ifEmpty { "/" }
            val files =
                listings.getOrPut(folder) { lookup.folder(credentials(), folder).orEmpty() }
            return BackupMatcher.inFolder(item, path, files)?.takeIf { verify(item, it) != Verdict.DIFFERENT }
        }

        private suspend fun searchAround(items: List<BackupLedgerItem>): List<ServerMediaFile> {
            val spans = items.map(BackupMatcher::searchSpan).sortedBy { it.first }
            val merged = ArrayList<LongRange>()
            for (span in spans) {
                val last = merged.lastOrNull()
                if (last != null && span.first <= last.last + 1) {
                    merged[merged.lastIndex] = last.first..maxOf(last.last, span.last)
                } else {
                    merged += span
                }
            }
            return merged.flatMap { lookup.byTime(credentials(), it.first, it.last) }.distinctBy { it.fileId }
        }

        private suspend fun byTime(item: BackupLedgerItem, candidates: List<ServerMediaFile>): Decision? {
            for (proposal: MatchProposal in BackupMatcher.byTime(item, candidates)) {
                when (verify(item, proposal.file)) {
                    Verdict.SAME -> return Decision.Server(proposal.file, BackupMatch.SERVER_HASH)
                    Verdict.UNKNOWN -> return Decision.Server(proposal.file, proposal.by)
                    Verdict.DIFFERENT -> Unit
                }
            }
            return null
        }

        /** Compares the server's checksum, where it has one, with the device file's bytes. */
        private suspend fun verify(item: BackupLedgerItem, file: ServerMediaFile): Verdict {
            val checksum = ServerChecksums.strongest(file.checksums) ?: return Verdict.UNKNOWN
            val local = hashes.hash(account.id, item, checksum.algorithm) ?: return Verdict.UNKNOWN
            return if (local.equals(checksum.hex, ignoreCase = true)) Verdict.SAME else Verdict.DIFFERENT
        }

        private suspend fun record(batch: List<BackupLedgerItem>, decided: Map<Long, Decision>) {
            val now = clock.now()
            // Rows a scan changed meanwhile (other bytes, gone) are left for the next pass.
            val current = dao.byIds(batch.map { it.rowId }).map { it.toModel() }.associateBy { it.rowId }
            val upserts = batch.mapNotNull { item ->
                val row = current[item.rowId]?.takeIf {
                    it.state == BackupState.RECONCILING && it.size == item.size && it.dateModified == item.dateModified
                } ?: return@mapNotNull null
                when (val decision = decided[item.rowId]) {
                    is Decision.Own -> row.copy(
                        state = BackupState.MATCHED,
                        matchedBy = BackupMatch.OWN_UPLOAD,
                        remotePath = decision.row.remotePath,
                        remoteFileId = decision.row.remoteFileId,
                        remoteEtag = decision.row.remoteEtag,
                        updatedAt = now,
                    ).also { count(BackupMatch.OWN_UPLOAD) }

                    is Decision.Server -> row.matched(decision.file, decision.by, now).also { count(decision.by) }

                    null -> row.copy(state = BackupState.QUEUED, updatedAt = now).also { queued++ }
                }
            }
            if (upserts.isNotEmpty()) dao.apply(upserts.map { it.toEntity() }, emptyList())
        }

        private fun count(by: BackupMatch) {
            matched[by] = (matched[by] ?: 0) + 1
        }
    }

    private sealed interface Decision {
        data class Own(val row: BackupLedgerItem) : Decision

        data class Server(val file: ServerMediaFile, val by: BackupMatch) : Decision
    }

    private enum class Verdict { SAME, DIFFERENT, UNKNOWN }

    private fun BackupLedgerItem.reconciling(now: Long) =
        copy(state = BackupStateMachine.move(state, BackupState.RECONCILING), updatedAt = now)

    private fun BackupLedgerItem.matched(file: ServerMediaFile, by: BackupMatch, now: Long) = copy(
        state = BackupStateMachine.move(state, BackupState.MATCHED),
        matchedBy = by,
        remotePath = file.path,
        remoteFileId = file.fileId,
        remoteEtag = file.etag,
        lastError = null,
        updatedAt = now,
    )

    private fun BackupLedgerItem.toDeviceMedia(id: Long) = DeviceMedia(
        id = id,
        volume = volume,
        relativePath = relativePath,
        displayName = displayName,
        mimeType = mimeType,
        video = video,
        size = size,
        dateTaken = dateTaken,
        dateModified = dateModified,
        dateAdded = dateAdded,
    )

    companion object {
        private const val TAG = "BackupReconciler"

        /** Files per batch: one SEARCH and one transaction each (as iOS's batches of up to 200). */
        const val BATCH = 200
    }
}
