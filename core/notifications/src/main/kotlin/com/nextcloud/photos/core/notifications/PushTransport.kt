/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications

import android.app.Activity
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.PushAvailability
import com.nextcloud.photos.core.model.PushTransportKind
import kotlinx.coroutines.flow.StateFlow

/**
 * How this build receives push (SPEC §7.21). The app's flavors implement it: Firebase Cloud Messaging with the
 * Nextcloud push proxy in gplay ([ProxyPushRegistrar]), a UnifiedPush distributor with the notifications app's web
 * push in generic ([WebPushRegistrar]). Play Services code stays in the gplay flavor (AGENTS.md).
 */
interface PushTransport {
    val kind: PushTransportKind

    /** Whether the device can receive push now; the app shows it in Settings › Notifications. */
    val availability: StateFlow<PushAvailability>

    /** Brings the registrations of [accounts] up to date (app start, new or removed accounts, a new push token). */
    suspend fun sync(accounts: List<Account>)

    /** Removes [account]'s registration, on the server and with the push service (account removal). */
    suspend fun unregister(account: Account)

    /** An activity of the app is in front (UnifiedPush can only link a distributor from one). */
    fun onActivity(activity: Activity) = Unit

    /** True when the user can choose the push provider (the UnifiedPush distributor). */
    val canChooseProvider: Boolean get() = false

    /** Lets the user choose the push provider; [onChosen] runs once a choice was made. */
    fun chooseProvider(activity: Activity, onChosen: () -> Unit) = Unit
}

/**
 * The push proxy for [ProxyPushRegistrar] ([PROXY], the one of the Files app and Talk), and the user agent sent to it.
 * A build without push has an empty [proxyServer].
 */
data class PushProxyConfig(val proxyServer: String, val userAgent: String) {
    companion object {
        const val PROXY = "https://push-notifications.nextcloud.com"
    }
}
