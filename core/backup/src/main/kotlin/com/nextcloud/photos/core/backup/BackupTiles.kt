/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupStatus
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The Quick Settings tiles (SPEC §7.18.5, the counterpart of the iOS Control Center controls): "Backup" (on/off) and
 * "Back up now", for the account shown in the app. They are components that exist only while the backup engine runs
 * ([BackupAvailability]); until then they cannot be added.
 */
@Singleton
class BackupTiles @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val components = listOf(BackupTileService::class.java, BackupNowTileService::class.java)

    fun setEnabled(enabled: Boolean) {
        val state = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        components.forEach {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, it),
                state,
                PackageManager.DONT_KILL_APP,
            )
        }
    }

    /** Asks the system to show the tiles' current state. */
    fun refresh() {
        components.forEach {
            runCatching { TileService.requestListeningState(context, ComponentName(context, it)) }
                .onFailure { error -> PhotosLog.w(TAG, "Tile not refreshed", error) }
        }
    }

    private companion object {
        const val TAG = "BackupTiles"
    }
}

/** What a tile shows (a pure description, so it can be tested without the system's Quick Settings). */
data class TileContent(val state: Int, val label: String, val subtitle: String?)

object BackupTileContent {
    /** "Backup": on while backup is on for the account (also while it waits or is stopped), off when off or paused. */
    fun toggle(resources: Resources, status: BackupStatus?): TileContent {
        val label = resources.getString(R.string.backup_tile_label)
        status ?: return TileContent(Tile.STATE_UNAVAILABLE, label, null)
        val state = when (status.phase) {
            BackupPhase.MANAGED_OFF -> Tile.STATE_UNAVAILABLE
            BackupPhase.OFF, BackupPhase.PAUSED, BackupPhase.NO_PERMISSION -> Tile.STATE_INACTIVE
            else -> Tile.STATE_ACTIVE
        }
        return TileContent(state, label, BackupStatusText.of(resources, status))
    }

    /** "Back up now": a button, highlighted while a run is busy. */
    fun backUpNow(resources: Resources, status: BackupStatus?): TileContent {
        val label = resources.getString(R.string.backup_now_tile_label)
        status ?: return TileContent(Tile.STATE_UNAVAILABLE, label, null)
        val state = when {
            status.phase == BackupPhase.MANAGED_OFF -> Tile.STATE_UNAVAILABLE
            status.phase.active -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        val subtitle = BackupStatusText.of(resources, status).takeIf { status.phase != BackupPhase.OFF }
        return TileContent(state, label, subtitle)
    }
}

/** The common part of both tiles: the account shown in the app, and its backup status while the tile is visible. */
abstract class BackupTileBase : TileService() {
    @Inject
    lateinit var accounts: AccountRepository

    @Inject
    lateinit var tracker: BackupStatusTracker

    @Inject
    lateinit var control: BackupControl

    @Inject
    lateinit var store: BackupSettingsStore

    @Inject
    lateinit var permissions: MediaPermissionSource

    private var scope: CoroutineScope? = null

    abstract fun content(status: BackupStatus?): TileContent

    abstract suspend fun click(account: com.nextcloud.photos.core.model.Account, status: BackupStatus)

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onStartListening() {
        super.onStartListening()
        scope?.cancel()
        scope = MainScope().also { scope ->
            scope.launch {
                accounts.currentAccount.flatMapLatest { account ->
                    if (account == null) flowOf(null) else tracker.status(account.id)
                }.collect { show(content(it)) }
            }
        }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val scope = scope ?: MainScope().also { scope = it }
        scope.launch(Dispatchers.Default) {
            val account = accounts.currentAccount.first() ?: return@launch openApp()
            val settings = store.current(account.id)
            // Not set up, or no access to the photos: the app asks (the setup or Settings › Backup).
            if (!settings.setUp || !permissions.state().canBackUp) return@launch openApp()
            val status = tracker.current(account.id)
            if (status.phase == BackupPhase.MANAGED_OFF) return@launch
            click(account, status)
        }
    }

    private fun show(content: TileContent) {
        val tile = qsTile ?: return
        tile.state = content.state
        tile.label = content.label
        tile.icon = Icon.createWithResource(this, R.drawable.ic_backup_tile)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = content.subtitle
        tile.contentDescription = listOfNotNull(content.label, content.subtitle).joinToString(", ")
        tile.updateTile()
    }

    private fun openApp() {
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }
}

/** "Backup" on/off. Turning it on starts a run at once; a paused backup is resumed. */
@AndroidEntryPoint
class BackupTileService : BackupTileBase() {
    override fun content(status: BackupStatus?) = BackupTileContent.toggle(resources, status)

    override suspend fun click(account: com.nextcloud.photos.core.model.Account, status: BackupStatus) {
        when (status.phase) {
            BackupPhase.OFF -> control.setOn(account.id, true)
            BackupPhase.PAUSED -> control.resume(account.id)
            else -> control.setOn(account.id, false)
        }
    }
}

/** "Back up now": a run at once (also resumes a paused backup, and turns backup on). */
@AndroidEntryPoint
class BackupNowTileService : BackupTileBase() {
    override fun content(status: BackupStatus?) = BackupTileContent.backUpNow(resources, status)

    override suspend fun click(account: com.nextcloud.photos.core.model.Account, status: BackupStatus) {
        if (status.phase == BackupPhase.OFF) control.setOn(account.id, true) else control.backUpNow(account.id)
    }
}
