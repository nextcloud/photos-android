/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.connectivity

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether the device has a network at all (SPEC §6.3 offline banner). Server problems are reported by the sync
 * ([com.nextcloud.photos.core.data.library.SyncStatus.failure]); this only tells "no network" apart from them.
 */
interface NetworkMonitor {
    /** True while the device has a network with internet capability; emits the current value first. */
    val online: Flow<Boolean>

    /**
     * True while the default network is metered (mobile data, a hotspot) or Data Saver restricts this app, as
     * "Wi-Fi only" settings understand it (SPEC §5.4 "Load originals automatically"); emits the current value first.
     */
    val metered: Flow<Boolean>
}

/**
 * [NetworkMonitor] on [ConnectivityManager]'s default network. "Validated" is not required: a Nextcloud on the local
 * network is reachable on a Wi-Fi without internet access.
 */
@Singleton
class ConnectivityNetworkMonitor @Inject constructor(@param:ApplicationContext private val context: Context) :
    NetworkMonitor {

    override val online: Flow<Boolean> = callbackFlow {
        val manager = context.getSystemService<ConnectivityManager>()
        if (manager == null) {
            trySend(true)
            awaitClose()
            return@callbackFlow
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            }

            override fun onLost(network: Network) {
                trySend(false)
            }
        }
        trySend(manager.isOnline())
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.conflate().distinctUntilChanged()

    override val metered: Flow<Boolean> = callbackFlow {
        val manager = context.getSystemService<ConnectivityManager>()
        if (manager == null) {
            trySend(false)
            awaitClose()
            return@callbackFlow
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(manager.isMetered(capabilities))
            }
        }
        trySend(manager.isMetered(manager.getNetworkCapabilities(manager.activeNetwork)))
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.conflate().distinctUntilChanged()

    /** Metered, or Data Saver is on and this app is not exempt. Unknown networks count as metered. */
    private fun ConnectivityManager.isMetered(capabilities: NetworkCapabilities?): Boolean {
        val notMetered = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        return !notMetered || restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
    }

    private fun ConnectivityManager.isOnline(): Boolean =
        getNetworkCapabilities(activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}
