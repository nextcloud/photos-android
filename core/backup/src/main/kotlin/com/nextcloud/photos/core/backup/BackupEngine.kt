/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

/**
 * Whether backup runs. Off until the uploads of SPEC §7.18.5 (WorkManager runs) are in: until then the setup and
 * Settings › Backup only store the user's choices, and say that backup starts in a later version. Nothing in the app
 * schedules backup work while this is false, not even the ledger's MediaStore passes (§7.18.3, [BackupScanWorker]) or
 * duplicate protection (§7.18.4, [BackupReconciler]); only tests run [BackupScanner] and [BackupReconciler].
 */
object BackupEngine {
    const val AVAILABLE: Boolean = false
}
