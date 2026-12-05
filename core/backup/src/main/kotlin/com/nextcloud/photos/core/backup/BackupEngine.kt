/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

/**
 * Whether backup uploads anything. Off until the engine of SPEC §7.18.3–§7.18.5 (ledger, duplicate protection layers
 * 1–5, WorkManager runs) is in: until then the setup and Settings › Backup only store the user's choices, and say that
 * backup starts in a later version. Nothing in the app schedules backup work while this is false.
 */
object BackupEngine {
    const val AVAILABLE: Boolean = false
}
