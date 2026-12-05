/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.database.library.BackupFolderEntity
import com.nextcloud.photos.core.database.library.BackupLedgerDao
import com.nextcloud.photos.core.database.library.BackupVolumeEntity
import com.nextcloud.photos.core.domain.backup.LedgerChange
import com.nextcloud.photos.core.domain.backup.LedgerPlanner
import com.nextcloud.photos.core.domain.backup.LedgerScope
import com.nextcloud.photos.core.domain.backup.ScanCursor
import com.nextcloud.photos.core.domain.backup.ScanMode
import com.nextcloud.photos.core.domain.backup.StoredCursor
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.DeviceMedia
import com.nextcloud.photos.core.model.DeviceMediaKey
import com.nextcloud.photos.core.model.FilenameRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** What one pass over a volume did. */
data class VolumeScan(
    val mode: ScanMode,
    /** Files read in full from MediaStore. */
    val read: Int = 0,
    val added: Int = 0,
    val changed: Int = 0,
    val removed: Int = 0,
)

sealed interface ScanOutcome {
    /** Backup is off for the account, or MDM turned it off: the ledger is left as it is. */
    data object NotWanted : ScanOutcome

    /** No media permission: nothing is visible, and nothing may look deleted. */
    data object NoAccess : ScanOutcome

    /** @param volumes per volume; a volume that could not be read is missing and keeps its rows. */
    data class Done(val volumes: Map<String, VolumeScan>) : ScanOutcome
}

/** The current time in milliseconds; a function so tests can set it. */
fun interface BackupClock {
    fun now(): Long
}

/**
 * Brings the backup ledger of an account up to date with MediaStore (SPEC §7.18.3), incrementally: per volume, the
 * generation cursor says what changed since the last pass ([ScanCursor]), the [LedgerPlanner] decides the rows.
 * It never uploads and never talks to the server.
 *
 * A pass compares the few columns of [DeviceMediaKey] of the backed-up folders with the ledger, to find new, moved
 * and gone files, and reads in full only those, plus (Android 11+) the files whose `GENERATION_MODIFIED` passed the
 * cursor. One pass runs at a time.
 */
@Singleton
class BackupScanner @Inject constructor(
    private val databases: LibraryDatabases,
    private val store: BackupSettingsStore,
    private val permissions: MediaPermissionSource,
    private val features: ServerFeaturesRepository,
    private val managed: ManagedConfigurationRepository,
    private val media: DeviceMediaSource,
    private val clock: BackupClock,
) {
    private val mutex = Mutex()

    /** @param force compare everything ("Back up now", "Try again") */
    suspend fun scan(account: AccountId, force: Boolean = false): ScanOutcome = mutex.withLock {
        withContext(Dispatchers.IO) { pass(account, force) }
    }

    private suspend fun pass(account: AccountId, force: Boolean): ScanOutcome {
        val settings = store.current(account)
        if (!settings.wanted || managed.current().disableBackup) return ScanOutcome.NotWanted
        val access = permissions.state().access
        if (access == MediaAccess.NONE) return ScanOutcome.NoAccess
        val serverFeatures = features.observe(account).first()
        val dao = databases.get(account).backupLedgerDao()
        val now = clock.now()

        val folders = LedgerScope.enabledFolders(settings)
        val since = dao.folders().associate { LedgerScope.FolderKey(it.volume, it.relativePath) to it.since }
        val started = folders.map(LedgerScope.FolderKey::of).distinct().filter { it !in since }
        dao.upsertFolders(started.map { BackupFolderEntity(it.volume, it.relativePath, now / MILLIS_PER_SECOND) })
        val scope = LedgerScope(
            folders = folders,
            uploadExisting = settings.uploadExisting,
            folderSince = since + started.associateWith { now / MILLIS_PER_SECOND },
            rules = serverFeatures?.filenameRules ?: FilenameRules(),
            serverMajorVersion = serverFeatures?.version?.major,
        )
        val pass = Pass(dao, LedgerPlanner(scope), now)

        val volumes = LinkedHashMap<String, VolumeScan>()
        for (volume in scope.volumes) {
            val signature = scope.signature(volume) + "\naccess=$access"
            val paths = folders.filter { it.volume == volume }.map { it.relativePath }
            pass.volume(volume, paths, signature, access == MediaAccess.PARTIAL, force)?.let { volumes[volume] = it }
        }
        // Volumes no backed-up folder is on any more: their files left the backup.
        pass.apply(dao.outside(scope.volumes.toList()).map { pass.planner.gone(it.toModel(), now) })
        PhotosLog.i(TAG, "Pass: $volumes")
        return ScanOutcome.Done(volumes)
    }

    private inner class Pass(val dao: BackupLedgerDao, val planner: LedgerPlanner, val now: Long) {
        private var added = 0
        private var changed = 0
        private var removed = 0

        @Suppress("ReturnCount")
        suspend fun volume(
            volume: String,
            folders: List<String>,
            signature: String,
            partial: Boolean,
            force: Boolean,
        ): VolumeScan? {
            added = 0
            changed = 0
            removed = 0
            // Taken before anything is read: what changes from here on is for the next pass.
            val cursor = media.cursor(volume) ?: return null
            val stored = dao.volume(volume)
            val mode = ScanCursor.mode(
                stored = stored?.let { StoredCursor(it.version, it.generation, it.scope, it.fullScanAt) },
                current = cursor,
                scope = signature,
                partialAccess = partial,
                now = now,
                force = force,
            )
            if (stored != null && stored.version != cursor.version) {
                PhotosLog.i(TAG, "MediaStore was rebuilt, ids are new")
                dao.forgetIds(volume)
            }
            val keys = media.keys(volume, folders) ?: return null
            val known = dao.keys(volume).associateBy { it.mediaStoreId }
            val toRead = keys.filter { key ->
                val row = known[key.id]?.let {
                    DeviceMediaKey(
                        it.mediaStoreId,
                        it.relativePath,
                        it.displayName,
                        it.size,
                        it.dateModified,
                        it.generation,
                    )
                }
                ScanCursor.needsRead(mode, stored?.generation, key, row)
            }.map { it.id }
            val listed = keys.mapTo(HashSet()) { it.id }

            var read = 0
            for (chunk in toRead.chunked(CHUNK)) {
                val rows = media.read(volume, chunk) ?: return null
                read += rows.size
                found(chunk, rows)
            }
            gone(known.keys.filter { it !in listed })
            if (mode == ScanMode.FULL) reassign(volume)
            dao.upsertVolume(
                BackupVolumeEntity(
                    volume = volume,
                    version = cursor.version,
                    generation = cursor.generation,
                    scope = signature,
                    fullScanAt = if (mode == ScanMode.FULL) now else stored?.fullScanAt ?: now,
                ),
            )
            return VolumeScan(mode, read, added, changed, removed)
        }

        private suspend fun found(ids: List<Long>, rows: List<DeviceMedia>) {
            val entries = dao.byMediaStoreIds(ids).associateBy { it.mediaStoreId }
            val goneOnServer = dao.goneOnServerCount() > 0
            val changes = rows.map { row ->
                val known = entries[row.id]?.toModel()
                    ?: if (goneOnServer) {
                        // The same file under a new id (a rebuilt MediaStore): it keeps what is known on the server.
                        dao.goneOnServer(row.volume, row.relativePath, row.displayName, row.size)?.toModel()
                    } else {
                        null
                    }
                val exif = if (planner.needsExif(row, known)) media.exifDateTime(row) else null
                planner.found(row, known, exif, now)
            }
            // Listed, but gone before they were read.
            val returned = rows.mapTo(HashSet()) { it.id }
            val vanished = entries.values.filter {
                it.mediaStoreId !in returned
            }.map { planner.gone(it.toModel(), now) }
            apply(changes + vanished)
        }

        private suspend fun gone(ids: List<Long>) {
            for (chunk in ids.chunked(CHUNK)) {
                apply(dao.byMediaStoreIds(chunk).map { planner.gone(it.toModel(), now) })
            }
        }

        /** Rows that wait are assigned again: other folders, remote paths or "existing" may apply now. */
        private suspend fun reassign(volume: String) {
            var after = 0L
            while (true) {
                val page = dao.waiting(volume, after, CHUNK)
                if (page.isEmpty()) break
                apply(page.map { planner.reassign(it.toModel(), now) })
                after = page.last().id
            }
        }

        suspend fun apply(changes: List<LedgerChange>) {
            val upserts = changes.filterIsInstance<LedgerChange.Upsert>().map { it.item }
            val deletes = changes.filterIsInstance<LedgerChange.Delete>().map { it.rowId }
            if (upserts.isEmpty() && deletes.isEmpty()) return
            added += upserts.count { it.rowId == 0L }
            changed += upserts.count { it.rowId != 0L }
            removed += deletes.size
            dao.apply(upserts.map(BackupLedgerItem::toEntity), deletes)
        }
    }

    private companion object {
        const val TAG = "BackupScanner"
        const val CHUNK = 500
        const val MILLIS_PER_SECOND = 1000L
    }
}
