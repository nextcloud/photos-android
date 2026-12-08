/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.notifications

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.domain.links.DeepLink
import com.nextcloud.photos.core.domain.push.PhotoNotification
import com.nextcloud.photos.core.model.NotificationChannelId
import com.nextcloud.photos.core.model.PushAvailability
import com.nextcloud.photos.core.model.PushRegistrationState
import com.nextcloud.photos.core.testing.FakeAccountRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** When push registers, and what removing an account takes along (SPEC §7.21, §4.3). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class PushCoordinatorTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val accounts = FakeAccountRepository()
    private val notifications = AppNotifications(context)

    private suspend fun addAccount(user: String) =
        accounts.add(NewAccount.Own("https://cloud.example.com", user, user, OwnCredentials(user, "secret")))

    @Test
    fun registersWhenPushIsAvailableAndAccountsChange() = runTest(UnconfinedTestDispatcher()) {
        val transport = FakePushTransport(PushAvailability.NoDistributor(installed = true))
        val alice = addAccount("alice")
        PushCoordinator(transport, accounts, notifications).start(backgroundScope)
        assertEquals(emptyList<Any>(), transport.synced)

        // A distributor was chosen.
        transport.availability.value = PushAvailability.Ready("ntfy")
        assertEquals(listOf(listOf(alice)), transport.synced)

        val carol = addAccount("carol")
        assertEquals(listOf(alice, carol), transport.synced.last())
    }

    @Test
    fun removingAnAccountUnregistersAndRemovesItsNotifications() = runTest {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val transport = FakePushTransport()
        val registrations = InMemoryPushRegistrations()
        val alice = addAccount("alice")
        registrations.update(alice.id) { PushRecord(PushRegistrationState.REGISTERED, pushToken = "token") }
        notifications.show(
            alice,
            4,
            PhotoNotification(NotificationChannelId.ON_THIS_DAY, "Memories", "", DeepLink.OnThisDay()),
            showAccount = false,
        )

        PushAccountCleanup({ transport }, { accounts }, registrations, notifications).cleanUp(alice.id)

        assertEquals(listOf(alice), transport.unregistered)
        assertNull(registrations.get(alice.id))
        assertEquals(0, context.getSystemService(NotificationManager::class.java).activeNotifications.size)
    }
}
