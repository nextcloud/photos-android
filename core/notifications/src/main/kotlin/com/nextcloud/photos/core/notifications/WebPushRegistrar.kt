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
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind
import com.nextcloud.photos.core.model.PushRegistrationState
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.push.PushServer
import com.nextcloud.photos.core.network.push.WebPushResult
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Push without Google (generic, SPEC §7.21): a UnifiedPush distributor gives each account a Web Push endpoint, which
 * goes to the notifications app's web push (Nextcloud 34+, when the administrator turned it on; no push proxy). The
 * server is asked for the Photos app's notifications only, confirms the subscription by pushing an activation token
 * to it, and encrypts each push for the endpoint's key (the UnifiedPush library decrypts it).
 */
@Singleton
class WebPushRegistrar @Inject constructor(
    private val registrations: PushRegistrations,
    private val server: PushServer,
    private val accounts: AccountRepository,
    private val credentials: AccountCredentialsProvider,
) {
    /**
     * The server's VAPID key for registering [account] with the distributor; null when the account cannot have web
     * push (single sign-on, a server without web push), which is then recorded.
     */
    suspend fun vapidKey(account: Account): String? {
        if (account.kind == AccountKind.SSO) {
            registrations.update(account.id) { PushRecord(PushRegistrationState.FILES_APP_ACCOUNT) }
            return null
        }
        val own = credentials.basicOrNull(account) ?: return null
        return attempt(account.id) {
            server.webPushVapidKey(own).also { key ->
                if (key == null) setState(account.id, PushRegistrationState.SERVER_UNSUPPORTED)
            }
        }
    }

    /** The distributor gave [account] a new [endpoint] with its key ([publicKey], [auth]): tell the server. */
    suspend fun onNewEndpoint(account: AccountId, endpoint: String, publicKey: String, auth: String) {
        val own = own(account) ?: return
        attempt(account) {
            val state = when (
                server.registerWebPush(own, endpoint, publicKey, auth, PhotoNotifications.WEB_PUSH_APP_TYPES)
            ) {
                WebPushResult.ACTIVATION_PENDING -> PushRegistrationState.ACTIVATING
                WebPushResult.ACTIVE -> PushRegistrationState.REGISTERED
                WebPushResult.UNSUPPORTED -> PushRegistrationState.SERVER_UNSUPPORTED
            }
            registrations.update(account) { PushRecord(state = state, endpoint = endpoint) }
            PhotosLog.i(TAG, "Web push endpoint registered: $state")
        }
    }

    /** The server pushed the activation token of a new subscription. */
    suspend fun onActivation(account: AccountId, token: String) {
        val own = own(account) ?: return
        attempt(account) {
            server.activateWebPush(own, token)
            setState(account, PushRegistrationState.REGISTERED)
            PhotosLog.i(TAG, "Web push activated")
        }
    }

    /** The distributor could not register [account], or dropped its registration. */
    suspend fun onFailed(account: AccountId) = setState(account, PushRegistrationState.FAILED)

    /** Removes [account]'s subscription from the server (account removal, or the distributor unregistered it). */
    suspend fun unregister(account: Account) {
        val own = if (account.kind == AccountKind.OWN) credentials.basicOrNull(account) else null
        if (own != null && registrations.get(account.id)?.endpoint != null) {
            try {
                server.unregisterWebPush(own)
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                PhotosLog.w(TAG, "Web push unregistration failed", e)
            }
        }
        registrations.remove(account.id)
    }

    private suspend fun own(account: AccountId) =
        accounts.get(account)?.takeIf { it.kind == AccountKind.OWN }?.let { credentials.basicOrNull(it) }

    private suspend fun setState(account: AccountId, state: PushRegistrationState) =
        registrations.update(account) { (it ?: PushRecord()).copy(state = state) }

    private suspend fun <T> attempt(account: AccountId, call: suspend () -> T?): T? = try {
        call()
    } catch (e: CancellationException) {
        throw e
    } catch (e: NetworkException) {
        PhotosLog.w(TAG, "Web push registration failed", e)
        setState(account, PushRegistrationState.FAILED)
        null
    }

    private companion object {
        const val TAG = "WebPush"
    }
}
