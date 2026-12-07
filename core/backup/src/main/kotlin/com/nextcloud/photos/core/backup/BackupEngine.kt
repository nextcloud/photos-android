/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

/**
 * Whether backup runs. Off until the engine of SPEC §7.18.4–§7.18.5 (duplicate protection layers 1–5, WorkManager
 * uploads) is in: until then the setup and Settings › Backup only store the user's choices, and say that backup starts
 * in a later version. Nothing in the app schedules backup work while this is false, not even the ledger's MediaStore
 * passes (§7.18.3, [BackupScanWorker]); only tests run [BackupScanner].
 */
object BackupEngine {
    const val AVAILABLE: Boolean = false
}
