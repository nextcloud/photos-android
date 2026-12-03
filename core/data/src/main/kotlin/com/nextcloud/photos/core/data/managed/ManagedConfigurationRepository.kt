/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.managed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.RestrictionsManager
import android.os.Bundle
import androidx.core.content.ContextCompat
import com.nextcloud.photos.core.model.ManagedConfiguration
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

interface ManagedConfigurationRepository {
    /** The current managed configuration; updates when the MDM changes it while the app runs. */
    val configuration: Flow<ManagedConfiguration>

    fun current(): ManagedConfiguration
}

/** Reads app restrictions (res/xml/app_restrictions.xml) from the RestrictionsManager. */
@Singleton
class RestrictionsManagedConfigurationRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : ManagedConfigurationRepository {

    override fun current(): ManagedConfiguration {
        val manager = context.getSystemService(RestrictionsManager::class.java)
        return fromBundle(manager?.applicationRestrictions ?: Bundle.EMPTY)
    }

    override val configuration: Flow<ManagedConfiguration> = callbackFlow {
        trySend(current())
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(current())
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(Intent.ACTION_APPLICATION_RESTRICTIONS_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        awaitClose { context.unregisterReceiver(receiver) }
    }.distinctUntilChanged()

    companion object {
        const val SERVER_URL = "serverUrl"
        const val DISABLE_BACKUP = "disableBackup"
        const val DISABLE_EXTERNAL_SHARING = "disableExternalSharing"
        const val DISABLE_SCREENSHOTS = "disableScreenshots"

        fun fromBundle(bundle: Bundle) = ManagedConfiguration(
            serverUrl = bundle.getString(SERVER_URL)?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() },
            disableBackup = bundle.getBoolean(DISABLE_BACKUP, false),
            disableExternalSharing = bundle.getBoolean(DISABLE_EXTERNAL_SHARING, false),
            disableScreenshots = bundle.getBoolean(DISABLE_SCREENSHOTS, false),
        )
    }
}
