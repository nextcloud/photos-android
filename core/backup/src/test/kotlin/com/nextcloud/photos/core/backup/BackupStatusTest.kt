/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.app.Notification
import android.content.Context
import android.service.quicksettings.Tile
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * What the user sees of a backup (SPEC §7.18.5): the status from settings, ledger and the last run, the status line,
 * the Quick Settings tiles and the progress notification (a Live Update on Android 16).
 */
@RunWith(AndroidJUnit4::class)
class BackupStatusTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val resources = context.resources
    private val on = BackupSettings(wanted = true, setUp = true)
    private val account = AccountId("alice")

    private fun resolve(
        settings: BackupSettings = on,
        enabled: Boolean = true,
        managedOff: Boolean = false,
        canBackUp: Boolean = true,
        waiting: Int = 0,
        run: BackupStatus? = null,
    ) = BackupStatusRules.resolve(enabled, settings, managedOff, canBackUp, waiting, run)

    @Test
    fun statusFollowsSettingsLedgerAndTheLastRun() {
        assertEquals(BackupPhase.OFF, resolve(enabled = false).phase)
        assertEquals(BackupPhase.OFF, resolve(settings = on.copy(wanted = false)).phase)
        assertEquals(BackupPhase.MANAGED_OFF, resolve(managedOff = true).phase)
        assertEquals(
            BackupStatus(BackupPhase.PAUSED, total = 3),
            resolve(settings = on.copy(paused = true), waiting = 3),
        )
        assertEquals(BackupPhase.NO_PERMISSION, resolve(canBackUp = false).phase)
        assertEquals(BackupStatus(BackupPhase.UP_TO_DATE), resolve())
        assertEquals(BackupStatus(BackupPhase.WAITING, total = 4), resolve(waiting = 4))
        val running = BackupStatus(BackupPhase.UPLOADING, done = 1, total = 4)
        assertEquals(running, resolve(waiting = 3, run = running))
        // A stop the user has to know about stays until a run goes on.
        assertEquals(BackupPhase.QUOTA, resolve(waiting = 3, run = BackupStatus(BackupPhase.QUOTA)).phase)
        assertEquals(
            BackupPhase.WAITING_FOR_WIFI,
            resolve(waiting = 1, run = BackupStatus(BackupPhase.WAITING_FOR_WIFI)).phase,
        )
    }

    @Test
    fun statusLines() {
        assertEquals("Up to date", BackupStatusText.of(resources, BackupStatus(BackupPhase.UP_TO_DATE)))
        assertEquals(
            "Backing up 12 of 340",
            BackupStatusText.of(resources, BackupStatus(BackupPhase.UPLOADING, done = 11, total = 340)),
        )
        assertEquals("Waiting for Wi-Fi", BackupStatusText.of(resources, BackupStatus(BackupPhase.WAITING_FOR_WIFI)))
        assertEquals("Paused: battery saver", BackupStatusText.of(resources, BackupStatus(BackupPhase.BATTERY_SAVER)))
        assertEquals("5 photos wait", BackupStatusText.of(resources, BackupStatus(BackupPhase.WAITING, total = 5)))
    }

    @Test
    fun tiles() {
        val uploading = BackupStatus(BackupPhase.UPLOADING, done = 1, total = 3)
        assertEquals(
            TileContent(Tile.STATE_ACTIVE, "Backup", "Backing up 2 of 3"),
            BackupTileContent.toggle(resources, uploading),
        )
        assertEquals(Tile.STATE_INACTIVE, BackupTileContent.toggle(resources, BackupStatus(BackupPhase.OFF)).state)
        assertEquals(Tile.STATE_INACTIVE, BackupTileContent.toggle(resources, BackupStatus(BackupPhase.PAUSED)).state)
        assertEquals(Tile.STATE_ACTIVE, BackupTileContent.toggle(resources, BackupStatus(BackupPhase.UP_TO_DATE)).state)
        assertEquals(
            TileContent(Tile.STATE_UNAVAILABLE, "Backup", "Turned off by your organisation"),
            BackupTileContent.toggle(resources, BackupStatus(BackupPhase.MANAGED_OFF)),
        )
        assertEquals(TileContent(Tile.STATE_UNAVAILABLE, "Backup", null), BackupTileContent.toggle(resources, null))
        assertEquals(Tile.STATE_ACTIVE, BackupTileContent.backUpNow(resources, uploading).state)
        assertEquals(
            TileContent(Tile.STATE_INACTIVE, "Back up now", "Up to date"),
            BackupTileContent.backUpNow(resources, BackupStatus(BackupPhase.UP_TO_DATE)),
        )
        assertNull(BackupTileContent.backUpNow(resources, BackupStatus(BackupPhase.OFF)).subtitle)
    }

    @Test
    @Config(sdk = [ANDROID_16])
    fun theProgressIsALiveUpdateOnAndroid16() {
        val notification = BackupNotifications(context).progress(
            account,
            "Alice",
            BackupStatus(
                BackupPhase.UPLOADING,
                done = 11,
                total = 340,
                bytesDone = 25,
                bytesTotal = 100,
                current = "IMG_1.jpg",
            ),
        )
        val extras = notification.extras
        assertEquals("Backing up 12 of 340 photos", extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Alice · IMG_1.jpg", extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(listOf("Pause", "Cancel"), notification.actions.map { it.title.toString() })
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(Notification.ProgressStyle::class.java.name, extras.getString(Notification.EXTRA_TEMPLATE))
        assertEquals(25, extras.getInt(Notification.EXTRA_PROGRESS))
        assertTrue(extras.getBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING))
        assertEquals("12/340", notification.shortCriticalText)
    }

    @Test
    @Config(sdk = [ANDROID_14])
    fun theProgressIsAProgressBarBefore() {
        val notification = BackupNotifications(context).progress(
            account,
            null,
            BackupStatus(BackupPhase.UPLOADING, done = 1, total = 2, bytesDone = 50, bytesTotal = 100),
        )
        val extras = notification.extras
        assertEquals("Backing up 2 of 2 photos", extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertNull(extras.getCharSequence(Notification.EXTRA_TEXT))
        assertEquals(50, extras.getInt(Notification.EXTRA_PROGRESS))
        assertFalse(extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        assertEquals(NotificationCompat.CATEGORY_PROGRESS, notification.category)

        val checking = BackupNotifications(context).progress(account, null, BackupStatus(BackupPhase.CHECKING))
        assertEquals("Looking for new photos", checking.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertTrue(checking.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
    }

    private companion object {
        const val ANDROID_16 = 36
        const val ANDROID_14 = 34
    }
}
