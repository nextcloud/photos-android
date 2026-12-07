/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import kotlinx.coroutines.sync.Mutex
import javax.inject.Inject
import javax.inject.Singleton

/** One backup pass at a time: a MediaStore scan ([BackupScanner]) and duplicate protection ([BackupReconciler]). */
@Singleton
class BackupPassLock @Inject constructor() {
    val mutex = Mutex()
}
