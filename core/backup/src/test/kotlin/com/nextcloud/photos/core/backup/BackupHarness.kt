/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.managed.ManagedConfigurationRepository
import com.nextcloud.photos.core.domain.backup.UploadDestination
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.ManagedConfiguration
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.backup.BackupLookupService
import com.nextcloud.photos.core.testing.FakeAccountRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking

/**
 * The backup ledger of one account with its scanner and duplicate protection, over the device's (Robolectric's)
 * MediaStore and the given server lookups: the setting for [BackupReconcilerTest] and the server integration test.
 */
class BackupHarness(
    lookup: BackupLookupService,
    filesApp: (AccountCredentialsProvider) -> FilesAutoUploadDetector,
    serverUrl: String = "https://cloud.example.com",
    user: String = "alice",
    password: String = "secret",
) {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val databases = LibraryDatabases(context, AccountStorage(context))
    private val store = MemoryBackupSettingsStore()
    private val accounts = FakeAccountRepository()
    private val credentials = AccountCredentialsProvider(accounts)
    private val media = MediaStoreDeviceMedia(context)
    private val lock = BackupPassLock()
    private var now = START
    var managed = ManagedConfiguration()

    val account: Account = runBlocking {
        accounts.add(NewAccount.Own(serverUrl, user, user, OwnCredentials(user, password)))
    }
    private val id: AccountId get() = account.id

    private val features = object : ServerFeaturesRepository {
        override fun observe(id: AccountId): Flow<ServerFeatures?> = flowOf(ServerFeatures("33.0.0"))

        override suspend fun refresh(account: Account, force: Boolean) = error("not used")
    }
    private val managedRepository = object : ManagedConfigurationRepository {
        override val configuration: Flow<ManagedConfiguration> get() = flowOf(managed)

        override fun current() = managed
    }
    private val ledger = BackupLedger(databases, media)
    private val scanner = BackupScanner(
        databases = databases,
        store = store,
        permissions = { MediaPermissionState(MediaAccess.FULL, location = true) },
        features = features,
        managed = managedRepository,
        media = media,
        clock = { now },
        lock = lock,
    )
    val reconciler = BackupReconciler(
        databases = databases,
        store = store,
        features = features,
        managed = managedRepository,
        credentials = credentials,
        lookup = lookup,
        filesApp = filesApp(credentials),
        hashes = LocalHashes(ledger, media),
        media = media,
        lock = lock,
        clock = { now },
    )

    fun settings(change: (BackupSettings) -> BackupSettings) = runBlocking { store.update(id, change) }

    /** A MediaStore pass, then duplicate protection, as the backup worker runs them. */
    fun scanAndReconcile(force: Boolean = false): ReconcileOutcome = runBlocking {
        now += MINUTE
        scanner.scan(id, force)
        reconciler.reconcile(account)
    }

    fun reconcile(): ReconcileOutcome = runBlocking { reconciler.reconcile(account) }

    fun destination(mediaStoreId: Long): UploadDestination? =
        runBlocking { reconciler.destination(account, row(mediaStoreId).rowId) }

    fun rows(): List<BackupLedgerItem> = runBlocking { ledger.items(id) }

    fun row(mediaStoreId: Long): BackupLedgerItem = rows().single { it.mediaStoreId == mediaStoreId }

    /** What the uploader will record after an upload. */
    fun markUploaded(mediaStoreId: Long, path: String, fileId: Long) = runBlocking {
        val dao = databases.get(id).backupLedgerDao()
        val entity = dao.byMediaStoreId(mediaStoreId)!!
        dao.upsert(
            listOf(entity.copy(state = BackupState.UPLOADED.name, remotePath = path, remoteFileId = fileId)),
        )
    }

    fun cleanUp() = runBlocking { databases.cleanUp(id) }

    private companion object {
        const val START = 1_796_457_600_000L
        const val MINUTE = 60_000L
    }
}
