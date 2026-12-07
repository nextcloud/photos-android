/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * Where the backup of an account stands (SPEC §7.18.5, §7.18.6: "Up to date", "Backing up 12 of 340", "Waiting for
 * Wi-Fi", "Paused: battery saver"), for the progress notification, the Quick Settings tile and the backup screen.
 */
enum class BackupPhase {
    /** Backup is off for the account (or not set up). */
    OFF,

    /** MDM `disableBackup` (SPEC §5.1). */
    MANAGED_OFF,

    /** No access to the device's photos. */
    NO_PERMISSION,

    /** Nothing waits. */
    UP_TO_DATE,

    /** Files wait for the next run. */
    WAITING,

    /** Looking for new photos and asking the server which it has (§7.18.3, §7.18.4). */
    CHECKING,
    UPLOADING,

    /** The user paused it. */
    PAUSED,
    WAITING_FOR_WIFI,
    WAITING_FOR_CHARGING,
    WAITING_FOR_NETWORK,
    BATTERY_SAVER,
    DATA_SAVER,

    /** Stopped until the user does something: the server is full. */
    QUOTA,

    /** Stopped until the user does something: the login is no longer valid. */
    LOGIN,
    ;

    /** A run is busy. */
    val active: Boolean get() = this == CHECKING || this == UPLOADING
}

/**
 * @param done files of this run on the server (uploaded or found there)
 * @param total files of this run: [done] and those still to upload
 * @param bytesDone bytes of this run sent, including the file in progress
 * @param current name of the file being uploaded
 * @param failed files that failed for good in this run
 */
data class BackupStatus(
    val phase: BackupPhase,
    val done: Int = 0,
    val total: Int = 0,
    val bytesDone: Long = 0,
    val bytesTotal: Long = 0,
    val current: String? = null,
    val failed: Int = 0,
) {
    /** 0..1 by bytes, or null while nothing is known. */
    val progress: Float?
        get() = when {
            bytesTotal > 0 -> (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f)
            total > 0 -> (done.toFloat() / total).coerceIn(0f, 1f)
            else -> null
        }

    /** Files still to upload. */
    val left: Int get() = (total - done).coerceAtLeast(0)
}
