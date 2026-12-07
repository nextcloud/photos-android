/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** What the device is doing now, as far as backup cares (SPEC §7.18.5): network, battery saver, data saver, power. */
data class DeviceConditions(
    val connected: Boolean = true,
    /** A metered network (mobile data, a hotspot): "Wi-Fi only" files wait. */
    val metered: Boolean = false,
    /** Battery saver is on and the app is not exempt from battery optimisation (as the Files app's auto upload). */
    val batterySaver: Boolean = false,
    /** Data saver is on for this app: nothing goes over a metered network in the background. */
    val dataSaver: Boolean = false,
    val charging: Boolean = false,
)

fun interface BackupConditions {
    fun current(): DeviceConditions
}

class AndroidBackupConditions @Inject constructor(@param:ApplicationContext private val context: Context) :
    BackupConditions {
    override fun current(): DeviceConditions {
        val connectivity = context.getSystemService<ConnectivityManager>()
        val capabilities = connectivity?.let { it.getNetworkCapabilities(it.activeNetwork) }
        val connected = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val metered = connectivity?.isActiveNetworkMetered ?: true
        val power = context.getSystemService<PowerManager>()
        val batterySaver = power != null && power.isPowerSaveMode &&
            !power.isIgnoringBatteryOptimizations(context.packageName)
        val dataSaver = connectivity?.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return DeviceConditions(
            connected = connected,
            metered = metered,
            batterySaver = batterySaver,
            dataSaver = dataSaver,
            charging = plugged != 0,
        )
    }
}
