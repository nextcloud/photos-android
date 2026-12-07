/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.domain.backup.ScanCursor
import com.nextcloud.photos.core.domain.backup.ScanMode
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupSkipReason
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.FreeUpOptions
import com.nextcloud.photos.core.model.ManagedConfiguration
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.testing.FakeMediaStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import java.security.MessageDigest

/**
 * The ledger's MediaStore passes (SPEC §7.18.3) against an in-memory MediaStore with versions and generations:
 * incremental passes, adds, edits, moves, deletes, partial access and a rebuilt media database.
 */
@RunWith(AndroidJUnit4::class)
class BackupScannerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val account = AccountId("alice@cloud.example.com")
    private lateinit var media: FakeMediaStore
    private val databases = LibraryDatabases(context, AccountStorage(context))
    private val store = MemoryBackupSettingsStore()
    private var access = MediaAccess.FULL
    private var managed = ManagedConfiguration()
    private var now = START

    private val scanner by lazy {
        BackupScanner(
            databases = databases,
            store = store,
            permissions = { MediaPermissionState(access, location = true) },
            features = object : ServerFeaturesRepository {
                override fun observe(id: AccountId): Flow<ServerFeatures?> = flowOf(ServerFeatures("33.0.0"))

                override suspend fun refresh(account: Account, force: Boolean) = error("not used")
            },
            managed = object : ManagedConfigurationRepository {
                override val configuration: Flow<ManagedConfiguration> get() = flowOf(managed)

                override fun current() = managed
            },
            media = MediaStoreDeviceMedia(context),
            clock = { now },
        )
    }
    private val ledger by lazy { BackupLedger(databases, MediaStoreDeviceMedia(context)) }

    @Before
    fun setUp() = runBlocking {
        media = Robolectric.setupContentProvider(FakeMediaStore::class.java, MediaStore.AUTHORITY)
        settings { BackupSettings(wanted = true, setUp = true) }
    }

    @After
    fun tearDown() = runBlocking { databases.cleanUp(account) }

    private fun scan(force: Boolean = false): Map<String, VolumeScan> = runBlocking {
        now += MINUTE
        (scanner.scan(account, force) as ScanOutcome.Done).volumes
    }

    private fun settings(change: (BackupSettings) -> BackupSettings) = runBlocking { store.update(account, change) }

    private fun rows(): List<BackupLedgerItem> = runBlocking { ledger.items(account) }

    private fun row(id: Long) = rows().single { it.mediaStoreId == id }

    private fun primary(): VolumeScan = scan().getValue(FakeMediaStore.PRIMARY)

    @Test
    fun theFirstPassFindsTheCameraFolderWithItsRemotePaths() {
        val photo = media.insert("DCIM/Camera/", "IMG_1.jpg")
        val video = media.insert("DCIM/Camera/", "VID_1.mp4", video = true)
        val trip = media.insert("DCIM/Camera/Trip/", "IMG_2.jpg")
        media.insert("Pictures/Screenshots/", "Screenshot_1.png")
        media.insert("DCIM/Camera/", "IMG_pending.jpg", pending = true)

        val pass = primary()
        assertEquals(ScanMode.FULL, pass.mode)
        assertEquals(3, pass.added)
        assertEquals(setOf(photo, video, trip), rows().map { it.mediaStoreId }.toSet())
        assertTrue(rows().all { it.state == BackupState.PENDING && it.present })
        assertEquals("/InstantUpload/Camera/IMG_1.jpg", row(photo).remotePath)
        assertEquals("/InstantUpload/Camera/VID_1.mp4", row(video).remotePath)
        assertEquals("/InstantUpload/Camera/Trip/IMG_2.jpg", row(trip).remotePath)
        assertTrue(row(video).video)
        assertEquals("the third change", 3L, row(trip).generationModified)
        assertEquals(mapOf(BackupState.PENDING to 3), runBlocking { ledger.counts(account).first() })
    }

    @Test
    fun laterPassesReadOnlyWhatChanged() {
        repeat(FILES) { media.insert("DCIM/Camera/", "IMG_$it.jpg") }
        assertEquals(FILES, primary().read)

        media.resetCounters()
        val unchanged = primary()
        assertEquals(ScanMode.UNCHANGED, unchanged.mode)
        assertEquals(0, unchanged.read)
        // Two light queries (images, videos) and nothing read in full.
        assertEquals(2, media.queries)

        val added = media.insert("DCIM/Camera/", "IMG_new.jpg")
        val pass = primary()
        assertEquals(ScanMode.INCREMENTAL, pass.mode)
        assertEquals(1, pass.read)
        assertEquals(1, pass.added)
        assertEquals(BackupState.PENDING, row(added).state)
        assertEquals(FILES + 1, rows().size)
    }

    @Test
    fun editsMovesAndOtherColumnsAreTold() {
        val id = media.insert("DCIM/Camera/", "IMG_1.jpg")
        primary()

        media.update(id, "is_favorite" to 1)
        val favourite = primary()
        assertEquals("the generation tells", 1, favourite.read)
        assertEquals(media.generation, row(id).generationModified)
        assertEquals(BackupState.PENDING, row(id).state)

        media.update(id, "_size" to 2000L, "date_modified" to FakeMediaStore.DEFAULT_TIME + 60)
        val edited = primary()
        assertEquals(1, edited.changed)
        assertEquals(2000L, row(id).size)

        media.update(id, "relative_path" to "DCIM/Camera/Trip/")
        primary()
        assertEquals("/InstantUpload/Camera/Trip/IMG_1.jpg", row(id).remotePath)
    }

    @Test
    fun deletedAndMovedOutFilesLeaveUnlessTheyAreOnTheServer() {
        val deleted = media.insert("DCIM/Camera/", "IMG_1.jpg")
        val movedOut = media.insert("DCIM/Camera/", "IMG_2.jpg")
        val uploaded = media.insert("DCIM/Camera/", "IMG_3.jpg")
        primary()
        markOnServer(uploaded, BackupState.UPLOADED)

        media.remove(deleted)
        media.update(movedOut, "relative_path" to "Pictures/")
        media.remove(uploaded)
        val pass = primary()
        assertEquals(2, pass.removed)
        assertEquals(listOf(uploaded), rows().map { it.mediaStoreId })
        assertFalse("kept for duplicate protection", row(uploaded).present)
        assertEquals(BackupState.UPLOADED, row(uploaded).state)
        assertEquals(emptyMap<BackupState, Int>(), runBlocking { ledger.counts(account).first() })
    }

    @Test
    fun partialAccessSeesOnlyThePickedPhotos() {
        val first = media.insert("DCIM/Camera/", "IMG_1.jpg")
        val second = media.insert("DCIM/Camera/", "IMG_2.jpg")
        access = MediaAccess.PARTIAL
        media.showOnly(setOf(first))
        assertEquals(ScanMode.FULL, primary().mode)
        assertEquals(listOf(first), rows().map { it.mediaStoreId })

        // Picking one more does not move the generation; every pass with partial access compares everything.
        media.showOnly(setOf(first, second))
        val pass = primary()
        assertEquals(ScanMode.FULL, pass.mode)
        assertEquals(1, pass.read)
        assertEquals(setOf(first, second), rows().map { it.mediaStoreId }.toSet())

        // A photo no longer picked: it waited, so it goes.
        media.showOnly(setOf(second))
        primary()
        assertEquals(listOf(second), rows().map { it.mediaStoreId })

        // Full access again: another scope, everything is compared.
        access = MediaAccess.FULL
        media.showOnly(null)
        assertEquals(ScanMode.FULL, primary().mode)
        assertEquals(2, rows().size)
    }

    @Test
    fun aRebuiltMediaStoreKeepsWhatIsOnTheServer() {
        val uploaded = media.insert("DCIM/Camera/", "IMG_1.jpg")
        val waiting = media.insert("DCIM/Camera/", "IMG_2.jpg")
        primary()
        markOnServer(uploaded, BackupState.MATCHED)

        val ids = media.rebuild()
        val pass = primary()
        assertEquals(ScanMode.FULL, pass.mode)
        val newUploaded = ids.getValue(uploaded)
        assertEquals(setOf(newUploaded, ids.getValue(waiting)), rows().map { it.mediaStoreId }.toSet())
        assertEquals(BackupState.MATCHED, row(newUploaded).state)
        assertTrue(row(newUploaded).present)
        assertEquals("/Server/IMG_1.jpg", row(newUploaded).remotePath)
        assertEquals(BackupState.PENDING, row(ids.getValue(waiting)).state)
        assertEquals(2, rows().size)
    }

    @Test
    fun existingPhotosAreSkippedWhenOnlyNewOnesAreWanted() {
        settings { it.copy(uploadExisting = false) }
        val old = media.insert("DCIM/Camera/", "IMG_old.jpg", dateAdded = START / MILLIS - 10)
        primary()
        assertEquals(BackupState.SKIPPED, row(old).state)
        assertEquals(BackupSkipReason.EXISTING, row(old).skipReason)

        val taken = media.insert("DCIM/Camera/", "IMG_new.jpg", dateAdded = now / MILLIS + 30)
        primary()
        assertEquals(BackupState.PENDING, row(taken).state)

        // Switched on later: another scope, the skipped photo waits now.
        settings { it.copy(uploadExisting = true) }
        assertEquals(ScanMode.FULL, primary().mode)
        assertEquals(BackupState.PENDING, row(old).state)
    }

    @Test
    fun otherFolderChoicesAssignRemotePathsAgain() {
        val screenshot = media.insert("Pictures/Screenshots/", "Screenshot_1.png")
        val photo = media.insert("DCIM/Camera/", "IMG_1.jpg")
        primary()
        assertEquals(listOf(photo), rows().map { it.mediaStoreId })

        val screenshots = BackupFolder(relativePath = "Pictures/Screenshots/", name = "Screenshots", enabled = true)
        val camera = BackupFolder(relativePath = "DCIM/Camera/", name = "Camera", enabled = true, remotePath = "/Phone")
        settings { it.withFolder(screenshots).withFolder(camera) }
        assertEquals(ScanMode.FULL, primary().mode)
        assertEquals("/InstantUpload/Screenshots/Screenshot_1.png", row(screenshot).remotePath)
        assertEquals("/Phone/IMG_1.jpg", row(photo).remotePath)

        settings { it.withFolder(camera.copy(enabled = false)) }
        primary()
        assertEquals(listOf(screenshot), rows().map { it.mediaStoreId })
    }

    @Test
    fun foldersOnAnotherVolumeAreScannedOnTheirOwn() {
        val sd = media.insert("DCIM/Camera/", "IMG_sd.jpg", volume = SD_CARD)
        media.insert("DCIM/Camera/", "IMG_1.jpg")
        val sdCamera = BackupFolder(volume = SD_CARD, relativePath = "DCIM/Camera/", name = "Camera", enabled = true)
        settings { it.withFolder(sdCamera) }
        val passes = scan()
        assertEquals(setOf(FakeMediaStore.PRIMARY, SD_CARD), passes.keys)
        assertEquals(SD_CARD, row(sd).volume)

        // The card's folder switched off: its waiting files leave the backup.
        settings { it.withFolder(sdCamera.copy(enabled = false)) }
        assertEquals(setOf(FakeMediaStore.PRIMARY), scan().keys)
        assertNull(rows().firstOrNull { it.mediaStoreId == sd })
    }

    @Test
    fun nothingChangesWithoutBackupAccessOrWithMdm() = runBlocking {
        media.insert("DCIM/Camera/", "IMG_1.jpg")
        primary()
        settings { it.copy(wanted = false) }
        assertEquals(ScanOutcome.NotWanted, scanner.scan(account))
        settings { it.copy(wanted = true) }
        managed = ManagedConfiguration(disableBackup = true)
        assertEquals(ScanOutcome.NotWanted, scanner.scan(account))
        managed = ManagedConfiguration()
        access = MediaAccess.NONE
        assertEquals(ScanOutcome.NoAccess, scanner.scan(account))
        assertEquals("nothing looks deleted", 1, rows().size)
    }

    @Test
    fun theDailyPassComparesEverything() {
        media.insert("DCIM/Camera/", "IMG_1.jpg")
        primary()
        assertEquals(ScanMode.UNCHANGED, primary().mode)
        now += ScanCursor.FULL_SCAN_INTERVAL_MS
        assertEquals(ScanMode.FULL, primary().mode)
        assertEquals(ScanMode.FULL, scan(force = true).getValue(FakeMediaStore.PRIMARY).mode)
    }

    @Test
    fun theChecksumIsComputedOnceAndForgottenWhenTheFileChanges() = runBlocking {
        val bytes = "a photo".toByteArray()
        val id = media.insert("DCIM/Camera/", "IMG_1.jpg", bytes = bytes)
        primary()
        assertNull(row(id).contentHash)
        val expected = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals(expected, ledger.contentHash(account, id))
        assertEquals(expected, row(id).contentHash)

        media.update(id, "date_modified" to FakeMediaStore.DEFAULT_TIME + 1, bytes = "edited".toByteArray())
        primary()
        assertNull(row(id).contentHash)
        assertNotNull(ledger.contentHash(account, id))
        assertNull("not in the ledger", ledger.contentHash(account, UNKNOWN_ID))
    }

    /** Android 10: no generations, every pass compares `DATE_MODIFIED`, size, path and name. */
    @Config(sdk = [ANDROID_10])
    @Test
    fun withoutGenerationsEveryPassCompares() {
        val id = media.insert("DCIM/Camera/", "IMG_1.jpg")
        assertEquals(ScanMode.FULL, primary().mode)
        assertNull(row(id).generationModified)
        val again = primary()
        assertEquals(ScanMode.FULL, again.mode)
        assertEquals(0, again.read)

        media.update(id, "date_modified" to FakeMediaStore.DEFAULT_TIME + 1)
        val added = media.insert("DCIM/Camera/", "IMG_2.jpg")
        val pass = primary()
        assertEquals(2, pass.read)
        assertEquals(setOf(id, added), rows().map { it.mediaStoreId }.toSet())
    }

    private fun markOnServer(id: Long, state: BackupState) = runBlocking {
        val dao = databases.get(account).backupLedgerDao()
        val entity = dao.byMediaStoreId(id)!!
        dao.upsert(listOf(entity.copy(state = state.name, remotePath = "/Server/${entity.displayName}")))
    }

    private companion object {
        const val START = 1_796_457_600_000L
        const val MINUTE = 60_000L
        const val MILLIS = 1000L
        const val FILES = 20
        const val SD_CARD = "1234-5678"
        const val UNKNOWN_ID = 9999L
        const val ANDROID_10 = 29
    }
}

/** In memory, as [DataStoreBackupSettingsStore]. */
class MemoryBackupSettingsStore : BackupSettingsStore {
    private val all = MutableStateFlow<Map<AccountId, BackupSettings>>(emptyMap())

    override fun settings(account: AccountId): Flow<BackupSettings> = all.map { it[account] ?: BackupSettings() }

    override suspend fun update(account: AccountId, change: (BackupSettings) -> BackupSettings) =
        all.update { it + (account to change(it[account] ?: BackupSettings())) }

    override val offerShown: Flow<Boolean> = flowOf(true)

    override suspend fun setOfferShown() = Unit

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
