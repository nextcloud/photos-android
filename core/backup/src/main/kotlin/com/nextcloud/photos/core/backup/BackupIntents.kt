/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import android.content.Intent

/** How the backup's notifications open the backup screen (SPEC §7.18.6). */
object BackupIntents {
    /** The app's launcher activity opens the backup screen. */
    const val OPEN_BACKUP = "com.nextcloud.photos.action.OPEN_BACKUP"

    /** The app's launcher activity with [OPEN_BACKUP]; null when the app has none. */
    fun openBackup(context: Context): Intent? = context.packageManager.getLaunchIntentForPackage(context.packageName)
        ?.setAction(OPEN_BACKUP)
        ?.apply { categories?.toList()?.forEach(::removeCategory) }
        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
