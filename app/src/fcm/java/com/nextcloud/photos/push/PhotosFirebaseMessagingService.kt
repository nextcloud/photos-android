/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.push

import android.content.Intent
import com.google.firebase.messaging.Constants.MessageNotificationKeys
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.nextcloud.photos.core.notifications.PushMessageHandler
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/** Pushes from the Nextcloud push proxy through Firebase (gplay, SPEC §7.21). */
@AndroidEntryPoint
class PhotosFirebaseMessagingService : FirebaseMessagingService() {

    @Inject
    lateinit var handler: PushMessageHandler

    @Inject
    lateinit var transport: FirebasePushTransport

    /**
     * The proxy's messages may carry a notification flag with a placeholder text; Firebase would then show that by
     * itself instead of calling [onMessageReceived]. As the Files app, the flag is cleared so every message is
     * decrypted here (depends on firebase-messaging's internals).
     */
    override fun handleIntent(intent: Intent) {
        intent.removeExtra(ENABLE_NOTIFICATION_OLD)
        intent.removeExtra(MessageNotificationKeys.ENABLE_NOTIFICATION)
        intent.putExtra(MessageNotificationKeys.ENABLE_NOTIFICATION, "0")
        super.handleIntent(intent)
    }

    /** Runs on Firebase's background thread, which may block for a few seconds. */
    override fun onMessageReceived(message: RemoteMessage) {
        val subject = message.data[SUBJECT] ?: return
        val signature = message.data[SIGNATURE] ?: return
        runBlocking { withTimeoutOrNull(MESSAGE_TIMEOUT_MS) { handler.onProxyPush(subject, signature) } }
    }

    override fun onNewToken(token: String) {
        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.launch { transport.onNewToken(token) }
    }

    private companion object {
        const val SUBJECT = "subject"
        const val SIGNATURE = "signature"
        const val MESSAGE_TIMEOUT_MS = 15_000L

        /** The older key of the notification flag, not in [MessageNotificationKeys] (as the Files app). */
        const val ENABLE_NOTIFICATION_OLD = MessageNotificationKeys.NOTIFICATION_PREFIX_OLD + "e"
    }
}
