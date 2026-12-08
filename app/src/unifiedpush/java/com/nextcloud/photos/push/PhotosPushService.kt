/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.push

import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.notifications.PushMessageHandler
import com.nextcloud.photos.core.notifications.WebPushRegistrar
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage
import javax.inject.Inject

/** What the UnifiedPush distributor tells the app; the instance is the account id (generic, SPEC §7.21). */
@AndroidEntryPoint
class PhotosPushService : PushService() {

    @Inject
    lateinit var handler: PushMessageHandler

    @Inject
    lateinit var registrar: WebPushRegistrar

    @Inject
    lateinit var transport: UnifiedPushTransport

    @Inject
    lateinit var accounts: AccountRepository

    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        val keys = endpoint.pubKeySet
        if (keys == null) {
            // Web push needs the endpoint's key; distributors of UnifiedPush 2 and later give one.
            PhotosLog.w(TAG, "The distributor gave no web push key")
            launch { registrar.onFailed(AccountId(instance)) }
            return
        }
        launch { registrar.onNewEndpoint(AccountId(instance), endpoint.url, keys.pubKey, keys.auth) }
    }

    override fun onMessage(message: PushMessage, instance: String) {
        if (!message.decrypted) {
            PhotosLog.w(TAG, "A push that could not be decrypted")
            return
        }
        launch { handler.onWebPush(AccountId(instance), message.content) }
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        PhotosLog.w(TAG, "The distributor could not register: $reason")
        launch { registrar.onFailed(AccountId(instance)) }
    }

    override fun onUnregistered(instance: String) {
        launch {
            accounts.get(AccountId(instance))?.let { registrar.unregister(it) }
            transport.onUnregistered()
        }
    }

    /** The service may be gone before the work is done; the process usually is not. */
    private fun launch(block: suspend () -> Unit) {
        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.launch { withTimeoutOrNull(WORK_TIMEOUT_MS) { block() } }
    }

    private companion object {
        const val TAG = "UnifiedPush"
        const val WORK_TIMEOUT_MS = 20_000L
    }
}
