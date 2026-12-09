/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.push

import com.nextcloud.android.lib.resources.notifications.ActivateWebPushRemoteOperation
import com.nextcloud.android.lib.resources.notifications.GetWebPushVapidKeyRemoteOperation
import com.nextcloud.android.lib.resources.notifications.RegisterWebPushRemoteOperation
import com.nextcloud.android.lib.resources.notifications.UnregisterWebPushRemoteOperation
import com.nextcloud.android.lib.resources.notifications.WebPushRegistration
import com.nextcloud.photos.core.model.ServerNotification
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.dataOrThrow
import com.nextcloud.photos.core.network.toNetworkException
import com.owncloud.android.lib.common.operations.RemoteOperationResult
import com.owncloud.android.lib.resources.notifications.GetNotificationRemoteOperation
import com.owncloud.android.lib.resources.notifications.RegisterAccountDeviceForNotificationsOperation
import com.owncloud.android.lib.resources.notifications.RegisterAccountDeviceForProxyOperation
import com.owncloud.android.lib.resources.notifications.UnregisterAccountDeviceForNotificationsOperation
import com.owncloud.android.lib.resources.notifications.UnregisterAccountDeviceForProxyOperation
import com.owncloud.android.lib.resources.notifications.models.Notification
import com.owncloud.android.lib.resources.notifications.models.PushResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import javax.inject.Inject
import javax.inject.Singleton

/** What the server answers to a device registration for the push proxy (`POST …/notifications/api/v2/push`). */
data class ProxyDevice(
    /** Identifies this app password's device at the proxy. */
    val deviceIdentifier: String,
    /** The user's server key's signature of the device identifier, for the proxy. */
    val signature: String,
    /** The user's server public key (PEM): it signs every push. */
    val serverPublicKey: String,
)

/** A web push registration's outcome (notifications app of Nextcloud 34+). */
enum class WebPushResult {
    /** New subscription: the server pushes an activation token next. */
    ACTIVATION_PENDING,

    /** Already active. */
    ACTIVE,

    /** The server has no web push (Nextcloud 33 and older, or turned off by the administrator). */
    UNSUPPORTED,
}

/**
 * The server and push proxy calls of push notifications (SPEC §7.21), through android-library. Only own logins
 * ([ClientCredentials.Basic]): a registration belongs to the app password it is made with.
 */
interface PushServer {
    /** Registers the device's key for the push proxy at [proxyServer] with this app password. */
    suspend fun registerDevice(
        credentials: ClientCredentials.Basic,
        pushTokenHash: String,
        devicePublicKey: String,
        proxyServer: String,
    ): ProxyDevice

    /** Removes this app password's push proxy registration from the server. */
    suspend fun unregisterDevice(credentials: ClientCredentials.Basic)

    /** Tells the push proxy which push token the device of [device] has. */
    suspend fun registerAtProxy(proxyServer: String, pushToken: String, device: ProxyDevice, userAgent: String)

    /** Removes the device from the push proxy. */
    suspend fun unregisterAtProxy(proxyServer: String, device: ProxyDevice)

    /** The server's VAPID key for web push, or null when the server has no web push. */
    suspend fun webPushVapidKey(credentials: ClientCredentials.Basic): String?

    /** Registers a web push subscription for the app types [appTypes]. */
    suspend fun registerWebPush(
        credentials: ClientCredentials.Basic,
        endpoint: String,
        publicKey: String,
        auth: String,
        appTypes: String,
    ): WebPushResult

    /** Activates the web push subscription with the token the server pushed. */
    suspend fun activateWebPush(credentials: ClientCredentials.Basic, token: String)

    /** Removes the web push subscription of this app password. */
    suspend fun unregisterWebPush(credentials: ClientCredentials.Basic)

    /** The full notification [id], or null when it is gone (read or removed meanwhile). */
    suspend fun notification(credentials: ClientCredentials, id: Int): ServerNotification?
}

@Singleton
class NextcloudPushServer @Inject constructor(private val clients: NextcloudClientFactory) : PushServer {

    override suspend fun registerDevice(
        credentials: ClientCredentials.Basic,
        pushTokenHash: String,
        devicePublicKey: String,
        proxyServer: String,
    ): ProxyDevice = withContext(Dispatchers.IO) {
        val result = RegisterAccountDeviceForNotificationsOperation(pushTokenHash, devicePublicKey, proxyServer)
            .execute(clients.nextcloudClient(credentials))
        if (!result.isSuccess) throw result.failure("push registration")
        result.resultData?.toDevice() ?: throw NetworkException(NetworkFailure.OTHER, "Incomplete push registration")
    }

    override suspend fun unregisterDevice(credentials: ClientCredentials.Basic) = withContext(Dispatchers.IO) {
        val result = UnregisterAccountDeviceForNotificationsOperation().execute(clients.nextcloudClient(credentials))
        // The server answers 202 (removed) or 200 (nothing registered); the operation only counts 200 as success.
        if (result.httpCode != HttpURLConnection.HTTP_ACCEPTED && result.httpCode != HttpURLConnection.HTTP_OK) {
            throw result.failure("push unregistration")
        }
    }

    override suspend fun registerAtProxy(
        proxyServer: String,
        pushToken: String,
        device: ProxyDevice,
        userAgent: String,
    ) = withContext(Dispatchers.IO) {
        val result = RegisterAccountDeviceForProxyOperation(
            proxyServer,
            pushToken,
            device.deviceIdentifier,
            device.signature,
            device.serverPublicKey,
            userAgent,
        ).run()
        if (!result.isSuccess) throw result.failure("push proxy registration")
    }

    override suspend fun unregisterAtProxy(proxyServer: String, device: ProxyDevice) = withContext(Dispatchers.IO) {
        val result = UnregisterAccountDeviceForProxyOperation(
            proxyServer,
            device.deviceIdentifier,
            device.signature,
            device.serverPublicKey,
        ).run()
        if (!result.isSuccess) throw result.failure("push proxy unregistration")
    }

    override suspend fun webPushVapidKey(credentials: ClientCredentials.Basic): String? = withContext(Dispatchers.IO) {
        val result = GetWebPushVapidKeyRemoteOperation().execute(clients.nextcloudClient(credentials))
        when {
            result.isSuccess -> result.resultData

            // Nextcloud 33 and older have no such route.
            result.httpCode == HttpURLConnection.HTTP_NOT_FOUND -> null

            else -> throw result.failure("web push key")
        }
    }

    override suspend fun registerWebPush(
        credentials: ClientCredentials.Basic,
        endpoint: String,
        publicKey: String,
        auth: String,
        appTypes: String,
    ): WebPushResult = withContext(Dispatchers.IO) {
        val result = RegisterWebPushRemoteOperation(endpoint, publicKey, auth, appTypes)
            .execute(clients.nextcloudClient(credentials))
        when {
            result.isSuccess -> when (result.resultData) {
                WebPushRegistration.ACTIVE -> WebPushResult.ACTIVE
                else -> WebPushResult.ACTIVATION_PENDING
            }

            result.httpCode == HttpURLConnection.HTTP_FORBIDDEN ||
                result.httpCode == HttpURLConnection.HTTP_NOT_FOUND -> WebPushResult.UNSUPPORTED

            else -> throw result.failure("web push registration ${result.message.orEmpty()}")
        }
    }

    override suspend fun activateWebPush(credentials: ClientCredentials.Basic, token: String) =
        withContext(Dispatchers.IO) {
            val result = ActivateWebPushRemoteOperation(token).execute(clients.nextcloudClient(credentials))
            if (!result.isSuccess) throw result.failure("web push activation ${result.message.orEmpty()}")
        }

    override suspend fun unregisterWebPush(credentials: ClientCredentials.Basic) = withContext(Dispatchers.IO) {
        val result = UnregisterWebPushRemoteOperation().execute(clients.nextcloudClient(credentials))
        if (!result.isSuccess) throw result.failure("web push unregistration")
    }

    // Interruptible: a push has only a few seconds, and a timeout should stop the request.
    override suspend fun notification(credentials: ClientCredentials, id: Int): ServerNotification? =
        runInterruptible(Dispatchers.IO) {
            val result = GetNotificationRemoteOperation(id).execute(clients.nextcloudClient(credentials))
            if (!result.isSuccess && result.httpCode == HttpURLConnection.HTTP_NOT_FOUND) {
                null
            } else {
                result.dataOrThrow().toModel()
            }
        }

    private fun RemoteOperationResult<*>.failure(what: String): NetworkException {
        val cause = toNetworkException()
        return NetworkException(cause.failure, "$what: ${cause.message}", cause.cause, httpStatus = cause.httpStatus)
    }
}

private fun PushResponse.toDevice(): ProxyDevice? {
    val identifier = deviceIdentifier ?: return null
    val signature = signature ?: return null
    val key = publicKey ?: return null
    return ProxyDevice(identifier, signature, key)
}

internal fun Notification.toModel() = ServerNotification(
    id = notificationId,
    app = app.orEmpty(),
    objectType = objectType.orEmpty(),
    objectId = objectId.orEmpty(),
    subject = subject.orEmpty(),
    message = message.orEmpty(),
    link = link.orEmpty(),
    parameters = subjectRichParameters.orEmpty().mapValues { (_, value) ->
        listOfNotNull(
            value.type?.let { "type" to it },
            value.id?.let { "id" to it },
            value.name?.let { "name" to it },
        ).toMap()
    },
)
