/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.domain.push.PhotoNotifications
import com.nextcloud.photos.core.domain.push.PushCrypto
import com.nextcloud.photos.core.domain.push.PushMessage
import com.nextcloud.photos.core.domain.push.PushMessages
import com.nextcloud.photos.core.network.push.NextcloudPushServer
import com.nextcloud.photos.core.network.push.ProxyDevice
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.URLDecoder
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.util.Base64

/**
 * Push registration with the notifications app (SPEC §7.21) against a real Nextcloud from scripts/test-server.sh;
 * skipped unless -Pphotos.testServer=<url> is given. With -Pphotos.testPushSink=<url> (the script's stand-in for the
 * push proxy) the whole way is tested: the server encrypts and signs a notification for the device key, the app
 * verifies, decrypts and reads it, fetches it, and reads the delete push when it is removed.
 */
@RunWith(AndroidJUnit4::class)
class PushServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private val sinkUrl: String? = System.getProperty("photos.testPushSink")?.takeIf { it.isNotBlank() }
    private val http = OkHttpClient()
    private val keys: KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(PushCrypto.KEY_SIZE) }
        .generateKeyPair()
    private lateinit var push: NextcloudPushServer
    private lateinit var credentials: ClientCredentials.Basic

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        push = NextcloudPushServer(NextcloudClientFactory(context, SsoAccounts(context)))
        // A registration belongs to an app password (the server refuses the login password).
        credentials = ClientCredentials.Basic(serverUrl!!, "admin", "admin", appPassword())
    }

    @After
    fun tearDown() {
        if (serverUrl == null) return
        runTest { runCatching { push.unregisterDevice(credentials) } }
        ocs("DELETE", "/ocs/v2.php/core/apppassword", auth = Credentials.basic("admin", credentials.appPassword))
    }

    @Test
    fun registersTheDeviceKeyAndUnregisters() = runTest {
        val device = push.registerDevice(
            credentials,
            PushCrypto.pushTokenHash("photos-test-${System.nanoTime()}"),
            PushCrypto.publicKeyPem(keys.public),
            "https://push-notifications.nextcloud.com",
        )

        assertTrue(device.deviceIdentifier.isNotEmpty())
        assertTrue(device.signature.isNotEmpty())
        // The user's key, which signs the pushes.
        assertNotNull(PushCrypto.publicKey(device.serverPublicKey))
        push.unregisterDevice(credentials)
        // Nothing left: unregistering again is fine.
        push.unregisterDevice(credentials)
    }

    @Test
    fun webPushIsNotOnNextcloud33() = runTest {
        // Nextcloud 34+ with web push on has a key; the default test server (33) has no web push.
        val key = push.webPushVapidKey(credentials)
        if (key != null) assertEquals(87, key.trimEnd('=').length)
    }

    @Test
    fun theServerPushesWhatTheAppCanReadAndFetch() = runTest {
        assumeTrue("No push sink (-Pphotos.testPushSink)", sinkUrl != null)
        val device = push.registerDevice(
            credentials,
            PushCrypto.pushTokenHash("photos-test-${System.nanoTime()}"),
            PushCrypto.publicKeyPem(keys.public),
            "http://push.internal:9999/",
        )
        val text = "Push test ${System.nanoTime()}"

        ocs(
            "POST",
            "/ocs/v2.php/apps/notifications/api/v2/admin_notifications/admin",
            form = mapOf("shortMessage" to text),
        )

        val message = eventually {
            pushed(device).filterIsInstance<PushMessage.Notification>().singleOrNull { it.subject == text }
        }
        assertEquals("admin_notifications", message.app)
        val notification = push.notification(credentials, message.nid)
        assertNotNull(notification)
        assertEquals(text, notification!!.subject)
        assertEquals("admin_notifications", notification.app)
        // Not the Photos app's: this app does not show it.
        assertNull(PhotoNotifications.route(notification, "admin"))

        ocs("DELETE", "/ocs/v2.php/apps/notifications/api/v2/notifications/${message.nid}")
        assertNotNull(eventually { pushed(device).firstOrNull { it == PushMessage.Delete(listOf(message.nid)) } })
        assertNull(push.notification(credentials, message.nid))
    }

    /** [read] once it has something; the server may send after it answered. */
    private fun <T : Any> eventually(read: () -> T?): T {
        repeat(SINK_TRIES) {
            read()?.let { return it }
            Thread.sleep(SINK_WAIT_MS)
        }
        return read() ?: error("Nothing pushed")
    }

    /** What the server pushed to [device]: each one verified with the user's key and decrypted with the device key. */
    private fun pushed(device: ProxyDevice): List<PushMessage> {
        val body = http.newCall(Request.Builder().url(sinkUrl!!).build()).execute().use { it.body.string() }
        return body.lines().filter { it.isNotBlank() }.flatMap { post ->
            post.split('&').map { URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }
        }.mapNotNull { json ->
            val payload = Json.parseToJsonElement(json) as? JsonObject ?: return@mapNotNull null
            if (payload["deviceIdentifier"]?.jsonPrimitive?.content != device.deviceIdentifier) return@mapNotNull null
            val subject = Base64.getDecoder().decode(payload.getValue("subject").jsonPrimitive.content)
            val signature = Base64.getDecoder().decode(payload.getValue("signature").jsonPrimitive.content)
            assertTrue(PushCrypto.verify(device.serverPublicKey, subject, signature))
            PushMessages.parse(PushCrypto.decrypt(keys.private, subject).decodeToString())
        }
    }

    private fun appPassword(): String {
        val body = ocs("GET", "/ocs/v2.php/core/getapppassword", auth = Credentials.basic("admin", "admin"))
        return Json.parseToJsonElement(body).jsonObject.getValue("ocs").jsonObject.getValue("data").jsonObject
            .getValue("apppassword").jsonPrimitive.content
    }

    private fun ocs(
        method: String,
        path: String,
        form: Map<String, String>? = null,
        auth: String = Credentials.basic("admin", credentials.appPassword),
    ): String {
        val body = form?.let { FormBody.Builder().apply { it.forEach { (k, v) -> add(k, v) } }.build() }
            ?: if (method == "GET") null else FormBody.Builder().build()
        val request = Request.Builder()
            .url("$serverUrl$path?format=json")
            .header("Authorization", auth)
            .header("OCS-APIRequest", "true")
            .method(method, body)
            .build()
        return http.newCall(request).execute().use { it.body.string() }
    }

    private companion object {
        const val SINK_TRIES = 20
        const val SINK_WAIT_MS = 250L
    }
}
