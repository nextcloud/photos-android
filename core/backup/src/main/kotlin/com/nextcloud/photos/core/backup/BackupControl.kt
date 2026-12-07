/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.nextcloud.photos.core.model.AccountId
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** What the user can do with a running backup (SPEC §7.18.5). */
interface BackupCommands {
    suspend fun pause(account: AccountId)

    suspend fun resume(account: AccountId)

    suspend fun backUpNow(account: AccountId)

    /**
     * "Back up now" on chosen photos (SPEC §7.18.7): they go first in a run that starts now, and a failed one is tried
     * again at once.
     */
    suspend fun backUp(account: AccountId, mediaStoreIds: Collection<Long>)
}

/**
 * What the user does with a backup from outside the backup screen (SPEC §7.18.5): the notification's Pause, Resume and
 * Cancel, the Quick Settings tiles' on/off and "Back up now", and the same in Settings › Backup.
 */
@Singleton
class BackupControl @Inject constructor(
    private val store: BackupSettingsStore,
    private val scheduler: BackupScheduler,
    private val notifications: BackupNotifications,
    private val tiles: BackupTiles,
    private val ledger: BackupLedger,
    private val priority: BackupPriority,
) : BackupCommands {
    /** Stops the run; nothing runs until [resume]. Uploads in progress keep their chunks for later. */
    override suspend fun pause(account: AccountId) {
        store.update(account) { it.copy(paused = true) }
        scheduler.cancel(account)
        notifications.paused(account)
        tiles.refresh()
    }

    override suspend fun resume(account: AccountId) {
        store.update(account) { it.copy(paused = false) }
        notifications.clearPaused(account)
        scheduler.runNow(account)
        tiles.refresh()
    }

    /** "Cancel" in the notification: this run stops; the next change or pass starts another. */
    fun cancelRun(account: AccountId) {
        scheduler.cancel(account)
        tiles.refresh()
    }

    /** "Back up now": also resumes a paused backup, and tries failed files again. */
    override suspend fun backUpNow(account: AccountId) {
        store.update(account) { it.copy(paused = false) }
        notifications.clear(account)
        scheduler.runNow(account)
        tiles.refresh()
    }

    override suspend fun backUp(account: AccountId, mediaStoreIds: Collection<Long>) {
        if (mediaStoreIds.isEmpty()) return
        ledger.retry(account, mediaStoreIds)
        priority.add(account, mediaStoreIds)
        backUpNow(account)
    }

    /** The on/off of the tile and Settings › Backup. On starts a run at once. */
    suspend fun setOn(account: AccountId, on: Boolean) {
        store.update(account) { it.copy(wanted = on, setUp = true, paused = false) }
        notifications.clear(account)
        if (on) scheduler.runNow(account) else scheduler.cancel(account)
        tiles.refresh()
    }
}

/** The actions of the backup notifications. */
@AndroidEntryPoint
class BackupActionReceiver : BroadcastReceiver() {
    @Inject
    lateinit var control: BackupControl

    override fun onReceive(context: Context, intent: Intent) {
        val account = intent.getStringExtra(EXTRA_ACCOUNT)?.let(::AccountId) ?: return
        val pending = goAsync()
        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.launch {
            try {
                when (intent.action) {
                    PAUSE -> control.pause(account)
                    RESUME -> control.resume(account)
                    CANCEL -> control.cancelRun(account)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val PAUSE = "com.nextcloud.photos.backup.PAUSE"
        const val RESUME = "com.nextcloud.photos.backup.RESUME"
        const val CANCEL = "com.nextcloud.photos.backup.CANCEL"
        const val EXTRA_ACCOUNT = "account"
    }
}
