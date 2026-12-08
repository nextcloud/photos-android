/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.domain.push.PushCrypto
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.NotificationChannelId
import com.nextcloud.photos.core.model.ServerNotification
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** Pushes become notifications on the right channel with the right link (SPEC §7.21), on Robolectric. */
@RunWith(AndroidJUnit4::class)
class PushMessageHandlerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val accounts = FakeAccountRepository()
    private val registrations = InMemoryPushRegistrations()
    private val server = FakePushServer()
    private val credentials = AccountCredentialsProvider(accounts)
    private val proxy = ProxyPushRegistrar(
        registrations,
        FakePushKeys(),
        server,
        credentials,
        PushProxyConfig("https://push-notifications.nextcloud.com", "test"),
    )
    private val webPush = WebPushRegistrar(registrations, server, accounts, credentials)
    private val notifications = AppNotifications(context)
    private val handler = PushMessageHandler(accounts, credentials, server, proxy, webPush, notifications)
    private val tokenHash = PushCrypto.pushTokenHash("token")

    private val onThisDay = """{"nid":4,"app":"photos","subject":"You have memories…","type":"onthisday",""" +
        """"id":"2026-12-08"}"""

    @Before
    fun setUp() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        // The app's launcher activity, which notification taps open.
        val launcher = ComponentName(context, "com.nextcloud.photos.MainActivity")
        shadowOf(context.packageManager).addActivityIfNotPresent(launcher)
        shadowOf(context.packageManager).addIntentFilterForActivity(
            launcher,
            IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
        )
    }

    private suspend fun alice(): Account {
        val alice = accounts.add(
            NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "secret")),
        )
        proxy.sync("token", listOf(alice))
        return alice
    }

    private suspend fun push(json: String) {
        val (subject, signature) = server.push(tokenHash, json)
        handler.onProxyPush(subject, signature)
    }

    private fun posted(): List<Pair<String, Notification>> =
        manager.activeNotifications.map { it.tag to it.notification }

    @Test
    fun onThisDayShowsTheServersNotificationAndOpensThatDay() = runTest {
        val alice = alice()
        server.notifications[4] = ServerNotification(
            id = 4,
            app = "photos",
            objectType = "onthisday",
            objectId = "2026-12-08",
            subject = "You have memories from 3 years ago",
        )

        push(onThisDay)

        val shown = manager.activeNotifications.single()
        assertEquals(AppNotifications.tag(alice.id), shown.tag)
        assertEquals(4, shown.id)
        val notification = shown.notification
        assertEquals(NotificationChannelId.ON_THIS_DAY.id, notification.channelId)
        assertEquals("You have memories from 3 years ago", notification.extras.getString(Notification.EXTRA_TITLE))
        val tap = shadowOf(notification.contentIntent).savedIntent
        assertEquals(Intent.ACTION_VIEW, tap.action)
        assertEquals("nc-photos://alice@cloud.example.com/onthisday/2026-12-08", tap.dataString)
        assertEquals("com.nextcloud.photos.MainActivity", tap.component?.className)
        // The channels exist for the system settings.
        val channels = manager.notificationChannels.map { it.id }
        assertTrue(channels.containsAll(listOf("on_this_day", "shared_albums", "comments")))
    }

    @Test
    fun otherAppsAreDroppedWithoutAsking() = runTest {
        alice()
        server.calls.clear()

        push("""{"nid":5,"app":"spreed","subject":"Anna mentioned you","type":"chat","id":"abc"}""")
        push("""{"nid":6,"app":"files_sharing","subject":"Anna shared a file","type":"share","id":"7"}""")

        assertEquals(emptyList<Pair<String, Notification>>(), posted())
        assertEquals(emptyList<String>(), server.calls)
    }

    @Test
    fun withoutTheServerThePushsSubjectIsShown() = runTest {
        alice()
        server.notificationFailure = NetworkException(NetworkFailure.UNREACHABLE)

        push(onThisDay)

        val notification = manager.activeNotifications.single().notification
        assertEquals("You have memories…", notification.extras.getString(Notification.EXTRA_TITLE))
    }

    @Test
    fun aNotificationReadMeanwhileIsNotShown() = runTest {
        alice()

        push(onThisDay)

        assertEquals(emptyList<Pair<String, Notification>>(), posted())
        assertEquals("notification 4", server.calls.last())
    }

    @Test
    fun deletePushesRemoveNotifications() = runTest {
        alice()
        listOf(4, 8, 9).forEach { id ->
            server.notifications[id] = ServerNotification(id, "photos", "onthisday", "2026-12-08", "Memories $id")
            push("""{"nid":$id,"app":"photos","subject":"s","type":"onthisday","id":"2026-12-08"}""")
        }
        assertEquals(3, manager.activeNotifications.size)

        push("""{"nid":4,"delete":true}""")
        assertEquals(listOf(8, 9), manager.activeNotifications.map { it.id }.sorted())

        push("""{"delete-all":true}""")
        assertEquals(0, manager.activeNotifications.size)
    }

    @Test
    fun severalAccountsNameTheAccount() = runTest {
        alice()
        accounts.add(NewAccount.Own("https://other.example.com", "carol", "Carol", OwnCredentials("carol", "x")))
        server.notifications[4] = ServerNotification(4, "photos", "onthisday", "2026-12-08", "Memories")

        push(onThisDay)

        val notification = manager.activeNotifications.single().notification
        assertEquals("alice@cloud.example.com", notification.extras.getString(Notification.EXTRA_SUB_TEXT))
    }

    @Test
    fun webPushActivatesAndShows() = runTest {
        val alice = alice()
        server.notifications[4] = ServerNotification(4, "photos", "onthisday", "2026-12-08", "Memories")

        handler.onWebPush(alice.id, """{"activationToken":"40e28f21"}""".toByteArray())
        handler.onWebPush(alice.id, onThisDay.toByteArray())

        assertTrue("activate alice 40e28f21" in server.calls)
        assertEquals(4, manager.activeNotifications.single().id)
    }

    @Test
    fun withoutPermissionNothingIsPosted() = runTest {
        alice()
        shadowOf(context as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        server.notifications[4] = ServerNotification(4, "photos", "onthisday", "2026-12-08", "Memories")

        push(onThisDay)

        assertEquals(0, manager.activeNotifications.size)
    }
}
