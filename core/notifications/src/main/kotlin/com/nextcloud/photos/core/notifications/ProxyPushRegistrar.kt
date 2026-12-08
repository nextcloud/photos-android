/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.domain.push.PushCrypto
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind
import com.nextcloud.photos.core.model.PushRegistrationState
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.push.PushServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.net.HttpURLConnection
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Push through the Nextcloud push proxy (gplay, as the Files app and iOS §7.21): per account, the device's public key
 * and the push token's hash go to the server (`POST /ocs/v2.php/apps/notifications/api/v2/push`), then the server's
 * answer and the token to the proxy (`POST <proxy>/devices`). The server encrypts each push with the device key and
 * signs it with the user's key, which tells the accounts apart.
 */
@Singleton
class ProxyPushRegistrar @Inject constructor(
    private val registrations: PushRegistrations,
    private val keys: PushKeys,
    private val server: PushServer,
    private val credentials: AccountCredentialsProvider,
    private val config: PushProxyConfig,
) {
    /** Registers each of [accounts] whose registration is missing or for another token. */
    suspend fun sync(token: String, accounts: List<Account>) {
        if (config.proxyServer.isEmpty() || token.isEmpty()) return
        accounts.forEach { account ->
            val record = registrations.get(account.id)
            if (record?.state == PushRegistrationState.REGISTERED && record.pushToken == token) return@forEach
            register(account, token, previous = record)
        }
    }

    private suspend fun register(account: Account, token: String, previous: PushRecord?) {
        if (account.kind == AccountKind.SSO) {
            registrations.update(account.id) { PushRecord(PushRegistrationState.FILES_APP_ACCOUNT) }
            return
        }
        val own = credentials.basicOrNull(account) ?: return
        registrations.update(account.id) { (it ?: PushRecord()).copy(state = PushRegistrationState.PENDING) }
        val state = try {
            val publicKey = PushCrypto.publicKeyPem(keys.publicKey(account.id))
            val device = server.registerDevice(own, PushCrypto.pushTokenHash(token), publicKey, config.proxyServer)
            server.registerAtProxy(config.proxyServer, token, device, config.userAgent)
            registrations.update(account.id) {
                PushRecord(
                    state = PushRegistrationState.REGISTERED,
                    pushToken = token,
                    deviceIdentifier = device.deviceIdentifier,
                    signature = device.signature,
                    serverPublicKey = device.serverPublicKey,
                )
            }
            PhotosLog.i(TAG, "Registered for push")
            return
        } catch (e: CancellationException) {
            throw e
        } catch (e: NetworkException) {
            PhotosLog.w(TAG, "Push registration failed", e)
            if (e.httpStatus == HttpURLConnection.HTTP_NOT_FOUND) {
                PushRegistrationState.SERVER_UNSUPPORTED
            } else {
                PushRegistrationState.FAILED
            }
        } catch (@Suppress("TooGenericExceptionCaught") e: RuntimeException) {
            PhotosLog.w(TAG, "Push registration failed", e)
            PushRegistrationState.FAILED
        }
        // Keep what the previous registration needs to be found and removed.
        registrations.update(account.id) { (previous ?: PushRecord()).copy(state = state) }
    }

    /** Removes [account]'s registration from the server and the proxy, and its key (account removal). */
    suspend fun unregister(account: Account) {
        val record = registrations.get(account.id)
        val own = credentials.basicOrNull(account)
        val device = record?.proxyDevice
        if (own != null && device != null) {
            bestEffort("server") { server.unregisterDevice(own) }
            if (config.proxyServer.isNotEmpty()) {
                bestEffort("proxy") { server.unregisterAtProxy(config.proxyServer, device) }
            }
        }
        keys.delete(account.id)
        registrations.remove(account.id)
    }

    /** The account whose server signed [subject] with [signature], or null when none did. */
    suspend fun accountFor(subject: ByteArray, signature: ByteArray): AccountId? =
        registrations.all.first().entries.firstOrNull { (_, record) ->
            val key = record.serverPublicKey
            key != null && PushCrypto.verify(key, subject, signature)
        }?.key

    /** The push message of [account] in [subject], decrypted with the device key; null when it does not fit. */
    fun decrypt(account: AccountId, subject: ByteArray): String? = keys.decrypt(account, subject)?.decodeToString()

    private suspend fun bestEffort(what: String, call: suspend () -> Unit) {
        try {
            call()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            PhotosLog.w(TAG, "Push unregistration at the $what failed", e)
        }
    }

    private companion object {
        const val TAG = "ProxyPush"
    }
}

/** The app password of an own login; null for single sign-on through the Files app (its password is not ours). */
internal suspend fun AccountCredentialsProvider.basicOrNull(account: Account): ClientCredentials.Basic? = try {
    credentials(account) as? ClientCredentials.Basic
} catch (_: NetworkException) {
    null
}
