/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.ManagedConfiguration
import com.nextcloud.photos.core.testing.FakeAccountRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Backup work follows the app's state (SPEC §7.18.5, WorkManager's test driver): nothing while the engine is off,
 * unique runs per account with the settings' constraints once it is on, pause and MDM `disableBackup` cancel them.
 */
@RunWith(AndroidJUnit4::class)
class BackupCoordinatorTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val store = MemoryBackupSettingsStore()
    private val accounts = FakeAccountRepository()
    private val engine = MutableStateFlow(false)
    private val managed = MutableStateFlow(ManagedConfiguration())
    private val scope = CoroutineScope(Dispatchers.Default)
    private lateinit var workManager: WorkManager
    private lateinit var alice: Account
    private lateinit var bob: Account

    @Before
    fun setUp() = runBlocking {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        workManager = WorkManager.getInstance(context)
        alice = accounts.add(NewAccount.Own("https://a.example.com", "alice", "Alice", OwnCredentials("alice", "x")))
        bob = accounts.add(NewAccount.Own("https://b.example.com", "bob", "Bob", OwnCredentials("bob", "x")))
        store.update(alice.id) {
            BackupSettings(wanted = true, setUp = true, wifiOnlyPhotos = true, chargingOnly = true)
        }
        store.update(bob.id) { BackupSettings(wanted = false, setUp = true) }
        val availability = object : BackupAvailability {
            override val developerSwitch = true
            override val enabled: Flow<Boolean> = engine
            override val developerEngine: Flow<Boolean> = engine

            override suspend fun setDeveloperEngine(on: Boolean) {
                engine.value = on
            }
        }
        val managedRepository = object : ManagedConfigurationRepository {
            override val configuration: Flow<ManagedConfiguration> = managed

            override fun current() = managed.value
        }
        BackupCoordinator(
            context,
            availability,
            managedRepository,
            accounts,
            store,
            BackupScheduler(context, store),
            BackupTiles(context),
        ).start(scope)
    }

    @After
    fun tearDown() = scope.cancel()

    private fun runs(account: Account) =
        workManager.getWorkInfosForUniqueWork(BackupScheduler.name(account.id)).get().filter { !it.state.isFinished }

    private fun tileEnabled() = context.packageManager.getComponentEnabledSetting(
        ComponentName(context, BackupTileService::class.java),
    ) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    private fun eventually(check: () -> Boolean) = runBlocking {
        withTimeout(TIMEOUT_MS) { while (!check()) delay(POLL_MS) }
    }

    @Test
    fun nothingRunsWhileTheEngineIsOff() = runBlocking {
        delay(SETTLE_MS)
        assertEquals(emptyList<WorkInfo>(), workManager.getWorkInfosByTag(BackupScheduler.TAG).get())
        assertEquals(emptyList<WorkInfo>(), workManager.getWorkInfosByTag(BackupScanWorker.TAG).get())
    }

    @Test
    fun accountsWithBackupOnGetTheirRunWithTheirConstraints() {
        engine.value = true
        eventually { runs(alice).isNotEmpty() }
        val run = runs(alice).single()
        assertEquals(WorkInfo.State.ENQUEUED, run.state)
        // Photos and videos only on Wi-Fi, only while charging, never on a low battery.
        assertEquals(NetworkType.UNMETERED, run.constraints.requiredNetworkType)
        assertTrue(run.constraints.requiresCharging())
        assertTrue(run.constraints.requiresBatteryNotLow())
        assertEquals(emptyList<WorkInfo>(), runs(bob))
        assertEquals(1, workManager.getWorkInfosForUniqueWork(BackupScanWorker.PERIODIC).get().size)
        assertTrue(tileEnabled())

        // Bob turns backup on, with photos over mobile data.
        runBlocking { store.update(bob.id) { it.copy(wanted = true) } }
        eventually { runs(bob).isNotEmpty() }
        assertEquals(NetworkType.CONNECTED, runs(bob).single().constraints.requiredNetworkType)

        // Alice allows mobile data: the waiting run gets the new constraint.
        runBlocking { store.update(alice.id) { it.copy(wifiOnlyPhotos = false, chargingOnly = false) } }
        eventually { runs(alice).singleOrNull()?.constraints?.requiredNetworkType == NetworkType.CONNECTED }
    }

    @Test
    fun pausingAndMdmCancelTheRuns() {
        engine.value = true
        eventually { runs(alice).isNotEmpty() }
        runBlocking { store.update(alice.id) { it.copy(paused = true) } }
        eventually { runs(alice).isEmpty() }
        runBlocking { store.update(alice.id) { it.copy(paused = false) } }
        eventually { runs(alice).isNotEmpty() }

        managed.value = ManagedConfiguration(disableBackup = true)
        eventually { workManager.getWorkInfosByTag(BackupScheduler.TAG).get().all { it.state.isFinished } }
        eventually {
            workManager.getWorkInfosForUniqueWork(BackupScanWorker.PERIODIC).get().all { it.state.isFinished }
        }
    }

    @Test
    fun turningTheEngineOffCancelsEverythingAndHidesTheTiles() {
        engine.value = true
        eventually { runs(alice).isNotEmpty() && tileEnabled() }
        engine.value = false
        eventually { runs(alice).isEmpty() && !tileEnabled() }
    }

    @Test
    fun removingAnAccountCancelsItsRun() {
        engine.value = true
        eventually { runs(alice).isNotEmpty() }
        val cleanup = BackupRunCleanup(
            BackupScheduler(context, store),
            BackupNotifications(context),
            BackupStatusTracker(
                availability = object : BackupAvailability {
                    override val developerSwitch = false
                    override val enabled: Flow<Boolean> = engine
                    override val developerEngine: Flow<Boolean> = engine

                    override suspend fun setDeveloperEngine(on: Boolean) = Unit
                },
                store = store,
                managed = object : ManagedConfigurationRepository {
                    override val configuration: Flow<ManagedConfiguration> = managed

                    override fun current() = managed.value
                },
                permissions = { MediaPermissionState(MediaAccess.FULL, location = true) },
                databases = LibraryDatabases(context, AccountStorage(context)),
            ),
        )
        runBlocking { cleanup.cleanUp(alice.id) }
        eventually { runs(alice).isEmpty() }
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
        const val POLL_MS = 20L
        const val SETTLE_MS = 300L
    }
}
