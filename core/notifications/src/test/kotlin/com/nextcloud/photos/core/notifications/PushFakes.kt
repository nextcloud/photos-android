/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications

import android.app.Activity
import com.nextcloud.photos.core.domain.push.PushCrypto
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.PushAvailability
import com.nextcloud.photos.core.model.PushTransportKind
import com.nextcloud.photos.core.model.ServerNotification
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.push.ProxyDevice
import com.nextcloud.photos.core.network.push.PushServer
import com.nextcloud.photos.core.network.push.WebPushResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PublicKey
import java.security.Signature
import java.util.Base64
import javax.crypto.Cipher

private fun rsaKeys(): KeyPair =
    KeyPairGenerator.getInstance("RSA").apply { initialize(PushCrypto.KEY_SIZE) }.generateKeyPair()

/** The device keys in memory instead of the Android Keystore. */
class FakePushKeys : PushKeys {
    val pairs = mutableMapOf<AccountId, KeyPair>()

    override fun publicKey(account: AccountId): PublicKey = pairs.getOrPut(account, ::rsaKeys).public

    override fun decrypt(account: AccountId, data: ByteArray): ByteArray? =
        pairs[account]?.let { runCatching { PushCrypto.decrypt(it.private, data) }.getOrNull() }

    override fun delete(account: AccountId) {
        pairs.remove(account)
    }
}

class InMemoryPushRegistrations : PushRegistrations {
    private val records = MutableStateFlow<Map<AccountId, PushRecord>>(emptyMap())
    private val asked = MutableStateFlow(false)

    override val all: Flow<Map<AccountId, PushRecord>> = records

    override suspend fun update(account: AccountId, change: (PushRecord?) -> PushRecord?) {
        records.update { map ->
            when (val next = change(map[account])) {
                null -> map - account
                else -> map + (account to next)
            }
        }
    }

    override val permissionAsked: Flow<Boolean> = asked

    override suspend fun setPermissionAsked() {
        asked.value = true
    }
}

/**
 * A notifications app and push proxy: it answers registrations as Nextcloud does (a user key that signs), and
 * [push] encrypts and signs a message for a registered device as the server's Push.php does (PKCS#1 v1.5).
 */
class FakePushServer : PushServer {
    val calls = mutableListOf<String>()
    val userKeys: KeyPair = rsaKeys()
    var registerFailure: NetworkException? = null
    var vapidKey: String? = "BDBjgrrl_tg2kS65iR8i3C-J856KrM3XMwv5s2NxXA4i0-A-WhKd9O08_WezNOK6X-ZzGrMtZgIhaR56CMhOSq0"
    var webPushResult = WebPushResult.ACTIVATION_PENDING
    val notifications = mutableMapOf<Int, ServerNotification>()
    var notificationFailure: Exception? = null

    /** The devices' public keys (PEM) by token hash, as the server keeps them. */
    val devices = mutableMapOf<String, String>()

    override suspend fun registerDevice(
        credentials: ClientCredentials.Basic,
        pushTokenHash: String,
        devicePublicKey: String,
        proxyServer: String,
    ): ProxyDevice {
        calls += "register ${credentials.userId} $pushTokenHash $proxyServer"
        registerFailure?.let { throw it }
        devices[pushTokenHash] = devicePublicKey
        return ProxyDevice("device-${credentials.userId}", "signature", PushCrypto.publicKeyPem(userKeys.public))
    }

    override suspend fun unregisterDevice(credentials: ClientCredentials.Basic) {
        calls += "unregister ${credentials.userId}"
    }

    override suspend fun registerAtProxy(
        proxyServer: String,
        pushToken: String,
        device: ProxyDevice,
        userAgent: String,
    ) {
        calls += "proxy $proxyServer $pushToken ${device.deviceIdentifier}"
    }

    override suspend fun unregisterAtProxy(proxyServer: String, device: ProxyDevice) {
        calls += "proxy unregister ${device.deviceIdentifier}"
    }

    override suspend fun webPushVapidKey(credentials: ClientCredentials.Basic): String? {
        calls += "vapid ${credentials.userId}"
        return vapidKey
    }

    override suspend fun registerWebPush(
        credentials: ClientCredentials.Basic,
        endpoint: String,
        publicKey: String,
        auth: String,
        appTypes: String,
    ): WebPushResult {
        calls += "webpush ${credentials.userId} $endpoint $appTypes"
        return webPushResult
    }

    override suspend fun activateWebPush(credentials: ClientCredentials.Basic, token: String) {
        calls += "activate ${credentials.userId} $token"
    }

    override suspend fun unregisterWebPush(credentials: ClientCredentials.Basic) {
        calls += "webpush unregister ${credentials.userId}"
    }

    override suspend fun notification(credentials: ClientCredentials, id: Int): ServerNotification? {
        calls += "notification $id"
        notificationFailure?.let { throw it }
        return notifications[id]
    }

    /** What the proxy forwards for [json] to the device registered with [tokenHash]: subject and signature. */
    fun push(tokenHash: String, json: String, signer: KeyPair = userKeys): Pair<String, String> {
        val encrypted = Cipher.getInstance(PushCrypto.PKCS1).run {
            init(Cipher.ENCRYPT_MODE, PushCrypto.publicKey(devices.getValue(tokenHash)))
            doFinal(json.toByteArray())
        }
        val signature = Signature.getInstance("SHA512withRSA").run {
            initSign(signer.private)
            update(encrypted)
            sign()
        }
        return Base64.getEncoder().encodeToString(encrypted) to Base64.getEncoder().encodeToString(signature)
    }
}

class FakePushTransport(
    availability: PushAvailability = PushAvailability.Ready(),
    override val kind: PushTransportKind = PushTransportKind.FIREBASE,
) : PushTransport {
    val synced = mutableListOf<List<Account>>()
    val unregistered = mutableListOf<Account>()
    val activities = mutableListOf<Activity>()

    override val availability: MutableStateFlow<PushAvailability> = MutableStateFlow(availability)

    override suspend fun sync(accounts: List<Account>) {
        synced += accounts
    }

    override suspend fun unregister(account: Account) {
        unregistered += account
    }

    override fun onActivity(activity: Activity) {
        activities += activity
    }
}
