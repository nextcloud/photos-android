/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.domain.push.PhotoNotifications
import com.nextcloud.photos.core.domain.push.PushMessage
import com.nextcloud.photos.core.domain.push.PushMessages
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.ServerNotification
import com.nextcloud.photos.core.network.push.PushServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Turns pushes into notifications (SPEC §7.21): finds the account, decrypts, drops what is not the Photos app's,
 * fetches the whole notification (its message and parameters; the push only has a shortened subject) and shows it.
 * When the fetch fails or takes too long, the push's own subject is shown.
 */
@Singleton
class PushMessageHandler @Inject constructor(
    private val accounts: AccountRepository,
    private val credentials: AccountCredentialsProvider,
    private val server: PushServer,
    private val proxy: ProxyPushRegistrar,
    private val webPush: WebPushRegistrar,
    private val notifications: AppNotifications,
) {
    /** A push from the push proxy (Firebase): `subject` and `signature`, both base64. */
    suspend fun onProxyPush(subject: String, signature: String) {
        val subjectBytes = decode(subject) ?: return
        val signatureBytes = decode(signature) ?: return
        val account = proxy.accountFor(subjectBytes, signatureBytes)
        if (account == null) {
            PhotosLog.w(TAG, "A push no account's server signed")
            return
        }
        val text = proxy.decrypt(account, subjectBytes) ?: return
        PushMessages.parse(text)?.let { handle(account, it) }
    }

    /** A web push for [account] (UnifiedPush), already decrypted. */
    suspend fun onWebPush(account: AccountId, content: ByteArray) {
        val message = PushMessages.parse(content.decodeToString()) ?: return
        if (message is PushMessage.Activation) {
            webPush.onActivation(account, message.token)
        } else {
            handle(account, message)
        }
    }

    internal suspend fun handle(accountId: AccountId, message: PushMessage) {
        when (message) {
            is PushMessage.Notification -> show(accountId, message)
            is PushMessage.Delete -> notifications.cancel(accountId, message.nids)
            PushMessage.DeleteAll -> notifications.cancelAll(accountId)
            is PushMessage.Activation -> Unit
        }
    }

    private suspend fun show(accountId: AccountId, push: PushMessage.Notification) {
        // Other apps' notifications are dropped before anything is fetched.
        if (push.app != PhotoNotifications.APP) return
        val account = accounts.get(accountId) ?: return
        val notification = when (val fetched = fetch(account, push.nid)) {
            is Fetched.Found -> fetched.notification

            // Read or removed meanwhile.
            Fetched.Gone -> return

            Fetched.Failed -> ServerNotification(
                id = push.nid,
                app = push.app,
                objectType = push.objectType,
                objectId = push.objectId,
                subject = push.subject,
            )
        }
        val routed = PhotoNotifications.route(notification, account.userId) ?: return
        notifications.show(account, push.nid, routed, showAccount = accounts.accounts.first().size > 1)
    }

    private suspend fun fetch(account: Account, id: Int): Fetched = try {
        withTimeoutOrNull(FETCH_TIMEOUT_MS) {
            server.notification(credentials.credentials(account), id)?.let(Fetched::Found) ?: Fetched.Gone
        } ?: Fetched.Failed
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        PhotosLog.w(TAG, "Could not fetch notification $id", e)
        Fetched.Failed
    }

    private sealed interface Fetched {
        data class Found(val notification: ServerNotification) : Fetched

        data object Gone : Fetched

        data object Failed : Fetched
    }

    private fun decode(value: String): ByteArray? = try {
        Base64.getMimeDecoder().decode(value)
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        const val TAG = "PushMessages"
        const val FETCH_TIMEOUT_MS = 8_000L
    }
}
