/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.backup.AndroidMediaPermissionSource
import com.nextcloud.photos.core.backup.BackupAvailability
import com.nextcloud.photos.core.backup.BackupCommands
import com.nextcloud.photos.core.backup.BackupEngine
import com.nextcloud.photos.core.backup.BackupSettingsStore
import com.nextcloud.photos.core.backup.FilesAutoUploadDetector
import com.nextcloud.photos.core.backup.FilesAutoUploadFolder
import com.nextcloud.photos.core.backup.MediaAccess
import com.nextcloud.photos.core.backup.MediaPermissions
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.AccountKind
import com.nextcloud.photos.core.model.BackupPhase
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupStatus
import com.nextcloud.photos.core.model.DateSubfolders
import com.nextcloud.photos.core.model.DeviceFolder
import com.nextcloud.photos.core.model.FreeUpOptions
import com.nextcloud.photos.core.model.ManagedConfiguration
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.testing.FakeAccountRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * The setup and settings logic with the app's real permission checks on Robolectric (SPEC §7.18.1, §7.18.2): full,
 * partial and refused access, folders with their defaults, the Files app's folders, and that saving only stores.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class BackupViewModelTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val account =
        Account(AccountId("1"), AccountKind.OWN, "https://cloud.example.com", "alice", "alice", "Alice")
    private val accounts = FakeAccountRepository(listOf(account))
    private val store = FakeBackupSettingsStore()
    private var availability = FakeBackupAvailability()
    private val commands = RecordingBackupCommands()
    private var status = BackupStatus(BackupPhase.UP_TO_DATE)
    private val camera = DeviceFolder(relativePath = "DCIM/Camera/", name = "Camera", photoCount = 120, videoCount = 4)
    private val trip = DeviceFolder(relativePath = "DCIM/Camera/Trip/", name = "Trip", photoCount = 8)
    private val screenshots =
        DeviceFolder(relativePath = "Pictures/Screenshots/", name = "Screenshots", photoCount = 30)
    private val filesCamera = FilesAutoUploadFolder("Camera", "/InstantUpload/Camera", DateSubfolders.YEAR_MONTH)
    private val detected = mutableListOf<Collection<String>>()
    private var managed = ManagedConfiguration()

    private val files = object : FilesAutoUploadDetector {
        override fun filesAppInstalled() = true

        override fun filesAppIntent(): Intent? = null

        override suspend fun detect(account: Account, names: Collection<String>): List<FilesAutoUploadFolder> {
            detected += names
            return listOf(filesCamera).filter { it.name in names }
        }
    }

    private val features = object : ServerFeaturesRepository {
        override fun observe(id: AccountId): Flow<ServerFeatures?> = flowOf(ServerFeatures("33.0.0"))

        override suspend fun refresh(account: Account, force: Boolean) = error("not used")
    }

    private fun viewModel() = BackupViewModel(
        accounts = accounts,
        store = store,
        deviceFolders = { listOf(screenshots, trip, camera) },
        permissions = AndroidMediaPermissionSource(app),
        files = files,
        serverFolders = { _, path -> if (path == "/") listOf("/Backup", "/InstantUpload") else emptyList() },
        features = features,
        managed = object : ManagedConfigurationRepository {
            override val configuration: Flow<ManagedConfiguration> = flowOf(managed)

            override fun current() = managed
        },
        availability = availability,
        statuses = { flowOf(status) },
        commands = commands,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun grantAll() = shadowOf(app).grantPermissions(
        MediaPermissions.READ_MEDIA_IMAGES,
        MediaPermissions.READ_MEDIA_VIDEO,
        MediaPermissions.READ_MEDIA_VISUAL_USER_SELECTED,
        android.Manifest.permission.ACCESS_MEDIA_LOCATION,
    )

    @Test
    fun startWithoutAccessAsksAndRefusalOffersTheSettings() = runTest {
        val vm = viewModel()
        backgroundCollect(vm)
        val state = vm.state
        assertEquals(MediaAccess.NONE, state.value.permission.access)
        vm.start()
        assertEquals(SetupStep.PERMISSION, state.value.step)
        vm.refreshPermission(asked = true)
        assertEquals(SetupStep.PERMISSION, state.value.step)
        assertTrue("After a refusal the system settings are offered", state.value.permissionAsked)
        assertTrue(state.value.folders.isEmpty())
    }

    @Test
    fun selectPhotosIsExplainedThenContinues() = runTest {
        val vm = viewModel()
        backgroundCollect(vm)
        vm.start()
        shadowOf(
            app,
        ).grantPermissions(
            MediaPermissions.READ_MEDIA_VISUAL_USER_SELECTED,
            android.Manifest.permission.ACCESS_MEDIA_LOCATION,
        )
        vm.refreshPermission(asked = true)
        assertEquals(MediaAccess.PARTIAL, vm.state.value.permission.access)
        assertEquals("Partial access stays on the explanation", SetupStep.PERMISSION, vm.state.value.step)
        vm.continueWithSelected()
        assertEquals(SetupStep.FOLDERS, vm.state.value.step)
        assertEquals(3, vm.state.value.folders.size)
    }

    @Test
    fun allowAllShowsTheFoldersWithCameraOnAndFilesFolderFound() = runTest {
        val vm = viewModel()
        backgroundCollect(vm)
        vm.start()
        grantAll()
        vm.refreshPermission(asked = true)
        val state = vm.state.value
        assertEquals(SetupStep.FOLDERS, state.step)
        assertEquals(listOf("Camera", "Screenshots", "Trip"), state.folders.map { it.device.name })
        val cameraRow = state.folders.first()
        assertTrue(cameraRow.settings.enabled)
        assertEquals("/InstantUpload/Camera", cameraRow.settings.remotePath)
        assertEquals(filesCamera, cameraRow.files)
        assertFalse(state.folders[1].settings.enabled)
        assertEquals("Camera", state.folders[2].includedIn)
        assertEquals(listOf(listOf("Screenshots", "Trip", "Camera")), detected.map { it.toList() })
    }

    @Test
    fun useTheFilesFolderThenSaveOnlyStoresTheChoices() = runTest {
        grantAll()
        val vm = viewModel()
        backgroundCollect(vm)
        vm.start()
        assertEquals(SetupStep.FOLDERS, vm.state.value.step)
        val key = vm.state.value.folders.first().key
        vm.useFilesFolder(key)
        vm.setFolderEnabled(vm.state.value.folders[1].key, true)
        vm.saveSetup()

        assertEquals(SetupStep.DONE, vm.state.value.step)
        val saved = store.settings(account.id).first()
        assertTrue(saved.wanted)
        assertTrue(saved.setUp)
        assertTrue(store.offerShown.first())
        val cameraSettings = saved.folders.single { it.name == "Camera" }
        assertEquals(DateSubfolders.YEAR_MONTH, cameraSettings.dateSubfolders)
        assertTrue(cameraSettings.sameAsFilesApp)
        assertTrue(saved.folders.single { it.name == "Screenshots" }.enabled)
        assertFalse("Nothing uploads before the backup engine is in", BackupEngine.AVAILABLE)
        assertFalse(vm.state.value.engineAvailable)
    }

    @Test
    fun changingTheLayoutLeavesTheFilesFolder() = runTest {
        grantAll()
        val vm = viewModel()
        backgroundCollect(vm)
        val key = vm.state.value.folders.first().key
        vm.useFilesFolder(key)
        assertTrue(vm.state.value.folder(key)!!.settings.sameAsFilesApp)
        vm.setDateSubfolders(key, DateSubfolders.YEAR)
        assertFalse(vm.state.value.folder(key)!!.settings.sameAsFilesApp)
        vm.setDateSubfolders(key, DateSubfolders.YEAR_MONTH)
        assertTrue(vm.state.value.folder(key)!!.settings.sameAsFilesApp)
    }

    @Test
    fun notNowRemembersTheOfferWithoutWantingBackup() = runTest {
        val vm = viewModel()
        backgroundCollect(vm)
        var finished = false
        vm.notNow { finished = true }
        assertTrue(finished)
        assertTrue(store.offerShown.first())
        val saved = store.settings(account.id).first()
        assertTrue(saved.setUp)
        assertFalse(saved.wanted)
    }

    @Test
    fun remoteFolderIsChosenFromTheServer() = runTest {
        grantAll()
        val vm = viewModel()
        backgroundCollect(vm)
        val key = vm.state.value.folders.first().key
        vm.openPicker(key)
        assertEquals(listOf("/Backup", "/InstantUpload"), vm.state.value.picker?.children)
        vm.browse(key, "/Backup")
        vm.usePicked()
        assertNull(vm.state.value.picker)
        assertEquals("/Backup", vm.state.value.folder(key)!!.settings.remotePath)
    }

    @Test
    fun organisationCanTurnBackupOff() = runTest {
        managed = ManagedConfiguration(disableBackup = true)
        val vm = viewModel()
        backgroundCollect(vm)
        assertTrue(vm.state.value.managedOff)
    }

    @Test
    fun releaseBuildsHaveNoDeveloperSwitch() = runTest {
        val vm = viewModel()
        backgroundCollect(vm)
        vm.setDeveloperEngine(true)
        assertFalse(vm.state.value.developerSwitch)
        assertFalse(vm.state.value.engineAvailable)
        assertNull("No status while the engine is off", vm.state.value.status)
    }

    @Test
    fun developerSwitchRunsTheEngineAndShowsItsStatus() = runTest {
        availability = FakeBackupAvailability(developerSwitch = true)
        status = BackupStatus(BackupPhase.UPLOADING, done = 2, total = 5)
        val vm = viewModel()
        backgroundCollect(vm)
        assertTrue(vm.state.value.developerSwitch)
        assertFalse(vm.state.value.engineAvailable)
        vm.setDeveloperEngine(true)
        assertTrue(vm.state.value.engineAvailable)
        assertTrue(vm.state.value.developerEngine)
        assertEquals(status, vm.state.value.status)
        vm.backUpNow()
        vm.pause()
        vm.resume()
        assertEquals(listOf("now", "pause", "resume"), commands.calls)
    }

    /** The state is shared while someone collects it, as the screen does. */
    private fun TestScope.backgroundCollect(vm: BackupViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }
    }
}

/** In memory, as [com.nextcloud.photos.core.backup.DataStoreBackupSettingsStore]. */
class FakeBackupSettingsStore : BackupSettingsStore {
    private val all = MutableStateFlow<Map<AccountId, BackupSettings>>(emptyMap())
    private val shown = MutableStateFlow(false)

    override fun settings(account: AccountId): Flow<BackupSettings> = all.map { it[account] ?: BackupSettings() }

    override suspend fun update(account: AccountId, change: (BackupSettings) -> BackupSettings) =
        all.update { it + (account to change(it[account] ?: BackupSettings())) }

    override val offerShown: Flow<Boolean> = shown

    override suspend fun setOfferShown() {
        shown.value = true
    }

    override suspend fun remove(account: AccountId) = all.update { it - account }

    override val developerEngine = MutableStateFlow(false)

    override suspend fun setDeveloperEngine(on: Boolean) {
        developerEngine.value = on
    }

    private val lastRuns = MutableStateFlow<Map<AccountId, Long>>(emptyMap())

    override fun lastRun(account: AccountId): Flow<Long?> = lastRuns.map { it[account] }

    override suspend fun setLastRun(account: AccountId, time: Long) = lastRuns.update { it + (account to time) }

    override val freeUpOptions = MutableStateFlow(FreeUpOptions())

    override suspend fun setFreeUpOptions(options: FreeUpOptions) {
        freeUpOptions.value = options
    }
}

/** A debuggable build's developer switch, in memory. */
class FakeBackupAvailability(override val developerSwitch: Boolean = false) : BackupAvailability {
    override val developerEngine = MutableStateFlow(false)
    override val enabled: Flow<Boolean> get() = developerEngine

    override suspend fun setDeveloperEngine(on: Boolean) {
        if (developerSwitch) developerEngine.value = on
    }
}

/** Records what Settings › Backup asked the runs to do. */
class RecordingBackupCommands : BackupCommands {
    val calls = mutableListOf<String>()

    override suspend fun pause(account: AccountId) {
        calls += "pause"
    }

    override suspend fun resume(account: AccountId) {
        calls += "resume"
    }

    override suspend fun backUpNow(account: AccountId) {
        calls += "now"
    }

    override suspend fun backUp(account: AccountId, mediaStoreIds: Collection<Long>) {
        calls += "backUp ${mediaStoreIds.joinToString()}"
    }
}
