/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.domain.push.PushCrypto
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.PushRegistrationState
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.push.WebPushResult
import com.nextcloud.photos.core.testing.FakeAccountRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** Push registration per account with fakes for the server and the push proxy (SPEC §7.21). */
class PushRegistrarTest {
    private val accounts = FakeAccountRepository()
    private val registrations = InMemoryPushRegistrations()
    private val keys = FakePushKeys()
    private val server = FakePushServer()
    private val credentials = AccountCredentialsProvider(accounts)
    private val proxy = ProxyPushRegistrar(
        registrations,
        keys,
        server,
        credentials,
        PushProxyConfig("https://push-notifications.nextcloud.com", "Nextcloud-Photos test"),
    )
    private val webPush = WebPushRegistrar(registrations, server, accounts, credentials)

    private suspend fun own(user: String): Account = accounts.add(
        NewAccount.Own("https://cloud.example.com", user, user, OwnCredentials(user, "app-password-$user")),
    )

    private suspend fun sso(): Account =
        accounts.add(NewAccount.Sso("https://work.example.com", "bob", "Bob", "bob", "bob@work.example.com"))

    @Test
    fun registersEachOwnAccountWithServerAndProxy() = runTest {
        val alice = own("alice")
        val carol = own("carol")

        proxy.sync("token-1", listOf(alice, carol))

        val hash = PushCrypto.pushTokenHash("token-1")
        assertEquals(
            listOf(
                "register alice $hash https://push-notifications.nextcloud.com",
                "proxy https://push-notifications.nextcloud.com token-1 device-alice",
                "register carol $hash https://push-notifications.nextcloud.com",
                "proxy https://push-notifications.nextcloud.com token-1 device-carol",
            ),
            server.calls,
        )
        val record = registrations.get(alice.id)!!
        assertEquals(PushRegistrationState.REGISTERED, record.state)
        assertEquals("token-1", record.pushToken)
        assertEquals("device-alice", record.deviceIdentifier)
        // One key per account, sent as the PEM the server accepts.
        assertTrue(keys.pairs.keys.containsAll(listOf(alice.id, carol.id)))
        assertEquals(451, server.devices.getValue(hash).length)
    }

    @Test
    fun registersAgainOnlyForANewToken() = runTest {
        val alice = own("alice")
        proxy.sync("token-1", listOf(alice))
        server.calls.clear()

        proxy.sync("token-1", listOf(alice))
        assertEquals(emptyList<String>(), server.calls)

        proxy.sync("token-2", listOf(alice))
        assertEquals(2, server.calls.size)
        assertEquals("token-2", registrations.get(alice.id)?.pushToken)
    }

    @Test
    fun filesAppAccountsAreNotRegistered() = runTest {
        val bob = sso()

        proxy.sync("token-1", listOf(bob))
        assertNull(webPush.vapidKey(bob))

        // Its app password is the Files app's: registering would take the Files app's push.
        assertEquals(emptyList<String>(), server.calls)
        assertEquals(PushRegistrationState.FILES_APP_ACCOUNT, registrations.get(bob.id)?.state)
    }

    @Test
    fun failuresAreRecordedAndTriedAgain() = runTest {
        val alice = own("alice")
        server.registerFailure = NetworkException(NetworkFailure.OTHER, "not installed", httpStatus = 404)
        proxy.sync("token-1", listOf(alice))
        assertEquals(PushRegistrationState.SERVER_UNSUPPORTED, registrations.get(alice.id)?.state)

        server.registerFailure = NetworkException(NetworkFailure.UNREACHABLE)
        proxy.sync("token-1", listOf(alice))
        assertEquals(PushRegistrationState.FAILED, registrations.get(alice.id)?.state)

        server.registerFailure = null
        proxy.sync("token-1", listOf(alice))
        assertEquals(PushRegistrationState.REGISTERED, registrations.get(alice.id)?.state)
    }

    @Test
    fun findsTheAccountBySignatureAndDecrypts() = runTest {
        val alice = own("alice")
        proxy.sync("token-1", listOf(alice))
        val message = """{"nid":4,"app":"photos","subject":"Hi","type":"onthisday","id":"2026-12-08"}"""
        val (subject, signature) = server.push(PushCrypto.pushTokenHash("token-1"), message)
        val subjectBytes = Base64.getDecoder().decode(subject)

        assertEquals(alice.id, proxy.accountFor(subjectBytes, Base64.getDecoder().decode(signature)))
        assertEquals(message, proxy.decrypt(alice.id, subjectBytes))
        // Signed by another server's key: nobody's.
        val (_, forged) = server.push(PushCrypto.pushTokenHash("token-1"), message, signer = FakePushServer().userKeys)
        assertNull(proxy.accountFor(subjectBytes, Base64.getDecoder().decode(forged)))
    }

    @Test
    fun unregisteringRemovesServerProxyKeyAndRecord() = runTest {
        val alice = own("alice")
        proxy.sync("token-1", listOf(alice))
        server.calls.clear()

        proxy.unregister(alice)

        assertEquals(listOf("unregister alice", "proxy unregister device-alice"), server.calls)
        assertNull(registrations.get(alice.id))
        assertTrue(alice.id !in keys.pairs)
    }

    @Test
    fun webPushAsksForPhotosNotificationsAndActivates() = runTest {
        val alice = own("alice")

        assertEquals(server.vapidKey, webPush.vapidKey(alice))
        webPush.onNewEndpoint(alice.id, "https://push.example.org/up/abc", "key", "auth")
        assertEquals(PushRegistrationState.ACTIVATING, registrations.get(alice.id)?.state)
        webPush.onActivation(alice.id, "40e28f21")
        assertEquals(PushRegistrationState.REGISTERED, registrations.get(alice.id)?.state)

        assertEquals(
            listOf(
                "vapid alice",
                "webpush alice https://push.example.org/up/abc photos",
                "activate alice 40e28f21",
            ),
            server.calls,
        )
        webPush.unregister(alice)
        assertEquals("webpush unregister alice", server.calls.last())
        assertNull(registrations.get(alice.id))
    }

    @Test
    fun webPushNeedsAServerThatHasIt() = runTest {
        val alice = own("alice")
        server.vapidKey = null
        assertNull(webPush.vapidKey(alice))
        assertEquals(PushRegistrationState.SERVER_UNSUPPORTED, registrations.get(alice.id)?.state)

        server.vapidKey = "key"
        server.webPushResult = WebPushResult.UNSUPPORTED
        webPush.onNewEndpoint(alice.id, "https://push.example.org/up/abc", "key", "auth")
        assertEquals(PushRegistrationState.SERVER_UNSUPPORTED, registrations.get(alice.id)?.state)

        server.webPushResult = WebPushResult.ACTIVE
        webPush.onNewEndpoint(alice.id, "https://push.example.org/up/abc", "key", "auth")
        assertEquals(PushRegistrationState.REGISTERED, registrations.get(alice.id)?.state)
    }
}
