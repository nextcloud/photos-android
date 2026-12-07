/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.BackupStatus
import com.nextcloud.photos.core.model.UploadError
import javax.inject.Inject
import javax.inject.Singleton

/** How a backup run ended, and what the worker does next. */
sealed interface RunResult {
    val phase: BackupPhase

    /** Nothing left to upload now; files that only go over Wi-Fi may wait ([BackupPhase.WAITING_FOR_WIFI]). */
    data class Done(override val phase: BackupPhase, val uploaded: Int, val failed: Int) : RunResult

    /** Backup is off, paused, turned off by MDM, or the app has no access to the photos: nothing ran. */
    data class NotWanted(override val phase: BackupPhase) : RunResult

    /** The server could not be reached, or the device saves battery or data: try again later, with backoff. */
    data class Retry(override val phase: BackupPhase) : RunResult

    /** Waits for the user: the server is full or the login is no longer valid. */
    data class Stopped(override val phase: BackupPhase) : RunResult
}

/**
 * One backup run for an account (SPEC §7.18.5): a ledger pass (§7.18.3), duplicate protection (§7.18.4), then the
 * uploads, oldest first, one file at a time. Per file, "Wi-Fi only" (videos by default) waits on a metered network.
 * It pauses on battery saver (unless the app may ignore battery optimisation, as the Files app's auto upload) and on
 * data saver over a metered network, unless the user asked for the run. After the queue another pass looks for what
 * arrived meanwhile.
 *
 * A file whose upload fails for a connection or server problem waits for the next run (the worker retries with
 * backoff) and is `FAILED` after [BackupUploader.MAX_ATTEMPTS]; a file the server refuses is `FAILED` with the reason.
 * A full server or an expired login stops the run.
 */
@Singleton
@Suppress("LongParameterList") // the gates and the steps of a run
class BackupRunner @Inject constructor(
    private val availability: BackupAvailability,
    private val store: BackupSettingsStore,
    private val managed: ManagedConfigurationRepository,
    private val permissions: MediaPermissionSource,
    private val conditions: BackupConditions,
    private val scanner: BackupScanner,
    private val reconciler: BackupReconciler,
    private val uploader: BackupUploader,
    private val databases: LibraryDatabases,
    private val clock: BackupClock,
    private val priority: BackupPriority,
) {
    /**
     * @param manual the user asked for it ("Back up now", the tile): a full pass, failed files are tried again, and
     *   battery saver does not hold it back
     * @param status every change of the run's state, for the notification and the tile
     */
    suspend fun run(account: Account, manual: Boolean, status: (BackupStatus) -> Unit = {}): RunResult {
        gate(account)?.let { phase ->
            status(BackupStatus(phase))
            return RunResult.NotWanted(phase)
        }
        hold(conditions.current(), manual)?.let { phase ->
            status(BackupStatus(phase))
            return RunResult.Retry(phase)
        }
        val dao = databases.get(account.id).backupLedgerDao()
        if (manual) dao.retryFailed(clock.now())
        val first = priority.of(account.id)
        val run = Run(account, store.current(account.id), manual, Progress(status))
        for (pass in 0 until MAX_PASSES) {
            run.pass(first = pass == 0)?.let { return it }
            if (!run.foundNew) break
        }
        priority.done(account.id, first)
        return run.finish()
    }

    /** One run: its passes, what it uploaded and what waits. */
    private inner class Run(
        val account: Account,
        val settings: BackupSettings,
        val manual: Boolean,
        val progress: Progress,
    ) {
        private val dao = databases.get(account.id).backupLedgerDao()
        private val tried = HashSet<Long>()
        private var uploaded = 0
        private var failed = 0
        private var waitingForWifi = false

        /** The last pass found files it had not tried yet. */
        var foundNew = false
            private set

        /** A ledger pass, duplicate protection, then the uploads; a result when the run has to stop. */
        suspend fun pass(first: Boolean): RunResult? {
            progress.phase(BackupPhase.CHECKING)
            scanner.scan(account.id, force = manual && first)
            if (reconciler.reconcile(account) is ReconcileOutcome.Failed) return retry(BackupPhase.WAITING_FOR_NETWORK)
            val queue = dao.queueSize()
            progress.queue(queue.count, queue.bytes)
            foundNew = false
            // What the user asked for goes first (SPEC §7.18.7 "Back up now" on chosen photos).
            val first = priority.of(account.id)
            if (first.isNotEmpty()) {
                dao.byMediaStoreIds(first.toList())
                    .filter { it.present && it.state in UPLOADABLE }
                    .sortedWith(compareBy({ it.dateModified }, { it.id }))
                    .forEach { row -> consider(row.toModel())?.let { return it } }
            }
            var afterModified = Long.MIN_VALUE
            var afterId = 0L
            while (true) {
                val row = dao.nextToUpload(afterModified, afterId)?.toModel() ?: break
                afterModified = row.dateModified
                afterId = row.rowId
                consider(row)?.let { return it }
            }
            return null
        }

        private suspend fun consider(row: BackupLedgerItem): RunResult? {
            val now = conditions.current()
            hold(now, manual)?.let { return retry(it) }
            if (now.metered && settings.wifiOnly(row)) {
                waitingForWifi = true
                progress.skip(row)
                return null
            }
            if (!tried.add(row.rowId)) return null
            foundNew = true
            progress.uploading(row)
            return upload(row)
        }

        private suspend fun upload(row: BackupLedgerItem): RunResult? {
            when (val outcome = uploader.upload(account, row) { progress.bytes(it) }) {
                is BackupUploadOutcome.Uploaded -> {
                    uploaded++
                    progress.done(row)
                }

                BackupUploadOutcome.Matched -> progress.done(row)

                BackupUploadOutcome.Changed -> progress.skip(row)

                is BackupUploadOutcome.Failed -> return failed(row, outcome.error)

                // The connection or the server has a problem: the next run (with backoff) goes on.
                is BackupUploadOutcome.Retry -> return retry(BackupPhase.WAITING_FOR_NETWORK)
            }
            return null
        }

        private fun failed(row: BackupLedgerItem, error: UploadError): RunResult? = when (error) {
            UploadError.QUOTA -> stop(BackupPhase.QUOTA)

            UploadError.UNAUTHORIZED -> stop(BackupPhase.LOGIN)

            else -> {
                failed++
                progress.failed(row)
                null
            }
        }

        private fun retry(phase: BackupPhase): RunResult {
            progress.phase(phase)
            return RunResult.Retry(phase)
        }

        private fun stop(phase: BackupPhase): RunResult {
            PhotosLog.w(TAG, "Backup stopped: $phase")
            progress.phase(phase)
            return RunResult.Stopped(phase)
        }

        fun finish(): RunResult {
            val phase = if (waitingForWifi) BackupPhase.WAITING_FOR_WIFI else BackupPhase.UP_TO_DATE
            progress.phase(phase)
            PhotosLog.i(TAG, "Backup run done: $uploaded uploaded, $failed failed, $phase")
            return RunResult.Done(phase, uploaded, failed)
        }
    }

    /** Why nothing runs for the account, or null when it may. */
    suspend fun gate(account: Account): BackupPhase? {
        val settings = store.current(account.id)
        return when {
            !availability.isEnabled() || !settings.wanted -> BackupPhase.OFF
            managed.current().disableBackup -> BackupPhase.MANAGED_OFF
            settings.paused -> BackupPhase.PAUSED
            !permissions.state().canBackUp -> BackupPhase.NO_PERMISSION
            else -> null
        }
    }

    private fun hold(conditions: DeviceConditions, manual: Boolean): BackupPhase? = when {
        !conditions.connected -> BackupPhase.WAITING_FOR_NETWORK

        conditions.batterySaver && !manual -> BackupPhase.BATTERY_SAVER

        // Android keeps background traffic off metered networks with data saver on.
        conditions.dataSaver && conditions.metered -> BackupPhase.DATA_SAVER

        else -> null
    }

    /** The counts of the run, reported on every change. */
    private class Progress(private val report: (BackupStatus) -> Unit) {
        private var status = BackupStatus(BackupPhase.CHECKING)
        private var currentSize = 0L
        private var finishedBytes = 0L

        fun phase(phase: BackupPhase) = emit(status.copy(phase = phase, current = null))

        /** What waits after a pass: the run's total grows by the files that are new to it. */
        fun queue(count: Int, bytes: Long) = emit(
            status.copy(
                total = maxOf(status.total, status.done + status.failed + count),
                bytesTotal = maxOf(status.bytesTotal, finishedBytes + bytes),
            ),
        )

        fun uploading(row: BackupLedgerItem) {
            currentSize = row.size
            emit(status.copy(phase = BackupPhase.UPLOADING, current = row.displayName, bytesDone = finishedBytes))
        }

        fun bytes(sent: Long) = emit(status.copy(bytesDone = finishedBytes + sent.coerceAtMost(currentSize)))

        fun done(row: BackupLedgerItem) {
            finishedBytes += row.size
            emit(status.copy(done = status.done + 1, bytesDone = finishedBytes, current = null))
        }

        fun failed(row: BackupLedgerItem) {
            finishedBytes += row.size
            emit(status.copy(failed = status.failed + 1, bytesDone = finishedBytes, current = null))
        }

        /** Not uploaded in this run (waits for Wi-Fi, or changed on the device). */
        fun skip(row: BackupLedgerItem) = emit(
            status.copy(
                total = (status.total - 1).coerceAtLeast(status.done + status.failed),
                bytesTotal = (status.bytesTotal - row.size).coerceAtLeast(finishedBytes),
            ),
        )

        private fun emit(next: BackupStatus) {
            status = next
            report(next)
        }
    }

    private companion object {
        const val TAG = "BackupRunner"

        /** Passes per run: after the queue, another look for photos taken meanwhile. */
        const val MAX_PASSES = 3

        /** The states the queue of a run takes (`nextToUpload`). */
        val UPLOADABLE = setOf(BackupState.QUEUED.name, BackupState.UPLOADING.name)
    }
}

/** Whether [row] waits for an unmetered network (SPEC §7.18.2: videos by default, photos optionally). */
fun BackupSettings.wifiOnly(row: BackupLedgerItem): Boolean = if (row.video) wifiOnlyVideos else wifiOnlyPhotos

/** Everything waits for Wi-Fi: the run needs an unmetered network. */
fun BackupSettings.allOverWifi(): Boolean = wifiOnlyVideos && wifiOnlyPhotos
