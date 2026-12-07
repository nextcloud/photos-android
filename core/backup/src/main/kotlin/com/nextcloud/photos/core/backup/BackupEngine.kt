/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import android.content.pm.ApplicationInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether backup runs for users. Off while product questions are open: the setup and Settings › Backup only store the
 * user's choices, and say that backup starts in a later version. While this is false nothing schedules backup work on
 * users' devices, not the ledger's MediaStore passes (§7.18.3), duplicate protection (§7.18.4) or the uploads
 * (§7.18.5). Debuggable builds (QA APKs) have a developer switch for testing ([BackupAvailability]).
 */
object BackupEngine {
    const val AVAILABLE: Boolean = false
}

/**
 * Whether the backup engine runs on this device: [BackupEngine.AVAILABLE], or in a debuggable build (QA, debug) the
 * developer switch in Settings › Backup, which is off by default.
 */
interface BackupAvailability {
    /** The developer switch is offered: the engine is not on for everyone and this build is debuggable. */
    val developerSwitch: Boolean

    val enabled: Flow<Boolean>

    /** The developer switch's own value. */
    val developerEngine: Flow<Boolean>

    suspend fun setDeveloperEngine(on: Boolean)
}

suspend fun BackupAvailability.isEnabled(): Boolean = enabled.first()

@Singleton
class AndroidBackupAvailability @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val store: BackupSettingsStore,
) : BackupAvailability {
    override val developerSwitch: Boolean
        get() = !BackupEngine.AVAILABLE && context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    override val enabled: Flow<Boolean>
        get() = when {
            BackupEngine.AVAILABLE -> flowOf(true)
            developerSwitch -> store.developerEngine
            else -> flowOf(false)
        }

    override val developerEngine: Flow<Boolean> get() = store.developerEngine.map { it && developerSwitch }

    override suspend fun setDeveloperEngine(on: Boolean) {
        if (developerSwitch) store.setDeveloperEngine(on)
    }
}
