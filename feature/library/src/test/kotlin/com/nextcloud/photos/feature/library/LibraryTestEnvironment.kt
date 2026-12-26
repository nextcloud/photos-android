/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nextcloud.photos.core.backup.BackupCommands
import com.nextcloud.photos.core.backup.NotBackedUpSource
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountHealth
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.albums.AlbumCoverStore
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.albums.AlbumSortOrders
import com.nextcloud.photos.core.data.editing.EditLibrary
import com.nextcloud.photos.core.data.editing.EditLooks
import com.nextcloud.photos.core.data.editing.EditPresetLibrary
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.folders.FolderRepository
import com.nextcloud.photos.core.data.library.ArchiveRepository
import com.nextcloud.photos.core.data.library.LaunchSyncGate
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.data.media.MediaProbes
import com.nextcloud.photos.core.data.memories.MemoriesRepository
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.data.people.PeopleRepository
import com.nextcloud.photos.core.data.search.PaletteRecentStore
import com.nextcloud.photos.core.data.search.RecentSearchStore
import com.nextcloud.photos.core.data.search.SearchRequests
import com.nextcloud.photos.core.data.search.SmartAlbumStore
import com.nextcloud.photos.core.data.sharing.PartnerFolders
import com.nextcloud.photos.core.data.sharing.PartnerSharing
import com.nextcloud.photos.core.data.tags.CullingRepository
import com.nextcloud.photos.core.data.tags.TagRepository
import com.nextcloud.photos.core.data.trash.TrashRepository
import com.nextcloud.photos.core.domain.media.ByteSource
import com.nextcloud.photos.core.editing.EditedFileSaver
import com.nextcloud.photos.core.editing.EditorSettings
import com.nextcloud.photos.core.editing.LookBatch
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.ReceivedShare
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.ReceivedShareService
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeFileOperations
import com.nextcloud.photos.core.testing.FakeFolderService
import com.nextcloud.photos.core.testing.FakeNetworkMonitor
import com.nextcloud.photos.core.testing.FakePeopleService
import com.nextcloud.photos.core.testing.FakePhotoIndexService
import com.nextcloud.photos.core.testing.FakeSettingsRepository
import com.nextcloud.photos.core.testing.FakeSharedFileService
import com.nextcloud.photos.core.testing.FakeTagService
import com.nextcloud.photos.core.testing.FakeTrashService
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import java.nio.ByteBuffer
import java.time.Clock

/** The real index, sync engine and outbox of one account over a fake server and network, for ViewModel tests. */
class LibraryTestEnvironment {
    val server = FakePhotoIndexService()
    val network = FakeNetworkMonitor()
    val accounts = FakeAccountRepository()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    val databases = LibraryDatabases(context, AccountStorage(context))
    val features = object : ServerFeaturesRepository {
        override fun observe(id: AccountId): Flow<ServerFeatures?> =
            flowOf(ServerFeatures("33.0.0", systemTags = true, photos = PhotosConfig()))

        override suspend fun refresh(account: Account, force: Boolean): Result<ServerFeatures> =
            Result.success(ServerFeatures("33.0.0", systemTags = true, photos = PhotosConfig()))
    }
    val credentials = AccountCredentialsProvider(accounts)

    // MockK: RemoteWipeService wraps android-library operations; these tests never get a 401.
    val health = AccountHealth(accounts, credentials, mockk(relaxed = true))
    val repository = LibraryRepository(databases)
    val partnerFolders = PartnerFolders(context)

    /** As in the app: the syncs of app start wait until the Library shows the index. */
    val launchGate = LaunchSyncGate()
    val sync = LibrarySync(
        databases,
        features,
        credentials,
        server,
        health,
        Clock.systemUTC(),
        partners = partnerFolders,
        launchGate = launchGate,
    )
    val albumService = FakeAlbumService()
    val tagService = FakeTagService()
    val files = FakeFileOperations()
    val outbox = Outbox(databases, credentials, files, albumService, { }, Clock.systemUTC(), tagService)
    val archives = ArchiveRepository(outbox, features)
    val tags = TagRepository(databases, credentials, tagService, outbox, Clock.systemUTC())
    val culling = CullingRepository(databases, credentials, tagService, outbox, features)
    val peopleService = FakePeopleService()
    val people = PeopleRepository(databases, credentials, peopleService, Clock.systemUTC())
    val trash = FakeTrashService()
    val trashRepository = TrashRepository(credentials, trash, features, sync)
    val sharedFiles = FakeSharedFileService()
    val covers = AlbumCoverStore(AccountStorage(context), databases, credentials, sharedFiles, Clock.systemUTC())
    val smartAlbums = SmartAlbumStore(AccountStorage(context), credentials, sharedFiles, Clock.systemUTC())
    val edits = EditLibrary(AccountStorage(context), credentials, sharedFiles, Clock.systemUTC())
    val looks = EditLooks(edits, Clock.systemUTC())

    // MockK: writing a look into files renders originals and uploads them (EditedFileSaver's own tests cover that).
    val fileSaver = mockk<EditedFileSaver>(relaxed = true)
    val editorSettings = EditorSettings(context)
    val presets = EditPresetLibrary(AccountStorage(context), credentials, sharedFiles, Clock.systemUTC())
    val lookBatch = LookBatch(looks, fileSaver, editorSettings, presets)
    val recentSearches = RecentSearchStore(AccountStorage(context))
    val searchRequests = SearchRequests()
    val paletteRecents = PaletteRecentStore(AccountStorage(context))
    val albums = AlbumRepository(databases, credentials, albumService, { }, Clock.systemUTC(), covers)
    val folderService = FakeFolderService()
    val folders = FolderRepository(databases, credentials, folderService, server, features, Clock.systemUTC())
    val receivedShares = mutableListOf<ReceivedShare>()
    val partners = PartnerSharing(
        partnerFolders,
        object : ReceivedShareService {
            override suspend fun sharedWithMe(credentials: ClientCredentials) = receivedShares.toList()
        },
        credentials,
        sync,
        features,
        folderService,
    )
    val settings = FakeSettingsRepository()
    val memories = MemoriesRepository(databases, repository, albums, Clock.systemUTC())
    val orders = AlbumSortOrders(settings, features, mockk(relaxed = true), credentials)

    /** File ids whose headers were read; every file is a 42-second MP4. */
    val probed = mutableListOf<Long>()
    val probes = MediaProbes(databases) { _, item ->
        probed += item.fileId
        MemoryByteSource(mp4(durationMs = 42_000))
    }

    /** The ledger's device photos that are not backed up yet (SPEC §7.18.7). */
    val device = MutableStateFlow<List<BackupLedgerItem>>(emptyList())
    val deviceSource = object : NotBackedUpSource {
        override fun library(account: AccountId): Flow<List<BackupLedgerItem>> = device

        override fun all(account: AccountId): Flow<List<BackupLedgerItem>> = device
    }

    /** "Back up now" on chosen device photos: their MediaStore ids. */
    val backedUp = mutableListOf<List<Long>>()
    val backup = object : BackupCommands {
        override suspend fun pause(account: AccountId) = Unit

        override suspend fun resume(account: AccountId) = Unit

        override suspend fun backUpNow(account: AccountId) = Unit

        override suspend fun backUp(account: AccountId, mediaStoreIds: Collection<Long>) {
            backedUp += mediaStoreIds.toList()
        }
    }

    suspend fun signIn(userId: String = "alice", server: String = "https://cloud.example.com"): Account =
        accounts.add(NewAccount.Own(server, userId, userId, OwnCredentials(userId, "pw")))

    suspend fun cleanUp(account: Account) {
        partnerFolders.forget(account.id)
        databases.cleanUp(account.id)
    }
}

/** A file in memory. */
class MemoryByteSource(private val bytes: ByteArray) : ByteSource {
    override val size = bytes.size.toLong()

    override suspend fun read(position: Long, length: Int): ByteArray {
        val start = position.toInt().coerceAtMost(bytes.size)
        return bytes.copyOfRange(start, minOf(bytes.size, start + length))
    }
}

/** The smallest MP4 with a duration: ftyp and a movie header (time scale 1000). */
fun mp4(durationMs: Int): ByteArray {
    fun box(type: String, content: ByteArray) =
        ByteBuffer.allocate(8 + content.size).putInt(8 + content.size).put(type.toByteArray()).put(content).array()
    val mvhd = ByteBuffer.allocate(100).putInt(0).putInt(0).putInt(0).putInt(1000).putInt(durationMs).array()
    return box("ftyp", "isom".toByteArray() + ByteArray(4)) + box("moov", box("mvhd", mvhd))
}
