/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.family

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountHealth
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.data.library.SyncReason
import com.nextcloud.photos.core.data.people.PeopleRepository
import com.nextcloud.photos.core.domain.family.FamilySuggestion
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.PhotosConfig
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.model.SharedFolder
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.family.SharedFolderService
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeFileOperations
import com.nextcloud.photos.core.testing.FakePeopleService
import com.nextcloud.photos.core.testing.FakePhotoIndexService
import com.nextcloud.photos.core.testing.remotePhoto
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.time.Clock

/** The family library (SPEC §8, as photos-apple `FamilyCoreTests` and `FamilyStoreTests`). */
@RunWith(AndroidJUnit4::class)
class FamilyLibraryTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val server = FakePhotoIndexService()
    private val files = FakeFileOperations()
    private val accounts = FakeAccountRepository()
    private val config = PhotosConfig(imageMimes = listOf("image/jpeg"), videoMimes = listOf("video/mp4"))
    private val features = object : ServerFeaturesRepository {
        override fun observe(id: AccountId): Flow<ServerFeatures?> = flowOf(ServerFeatures("33.0.0", photos = config))

        override suspend fun refresh(account: Account, force: Boolean): Result<ServerFeatures> =
            Result.success(ServerFeatures("33.0.0", photos = config))
    }
    private val family = SharedFolder("/Family", SharedFolder.Kind.RECEIVED, "Ben")
    private val folders = object : SharedFolderService {
        override suspend fun writableSharedFolders(credentials: ClientCredentials) = listOf(family)
    }
    private lateinit var databases: LibraryDatabases
    private lateinit var credentials: AccountCredentialsProvider
    private lateinit var sync: LibrarySync
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        credentials = AccountCredentialsProvider(accounts)
        val health = AccountHealth(accounts, credentials, mockk(relaxed = true))
        sync = LibrarySync(databases, features, credentials, server, health, Clock.systemUTC())
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private fun library(scope: CoroutineScope): FamilyLibrary {
        val file = File(temp.root, "family-${System.nanoTime()}.preferences_pb")
        return FamilyLibrary(
            PreferenceDataStoreFactory.create(scope = scope) { file },
            databases,
            credentials,
            folders,
            server,
            files,
            features,
            PeopleRepository(databases, credentials, FakePeopleService(), Clock.systemUTC()),
            sync,
            null,
            Clock.systemUTC(),
        )
    }

    /** A party the family folder has a photo of, and the user's own photos of that day: near, far, without place. */
    private suspend fun seedParty() {
        val party = BASE + HOUR
        server.put(
            remotePhoto(100, party, "/Family/party.jpg").copy(latitude = 52.52, longitude = 13.405),
            remotePhoto(1, party + HOUR, "/Photos/near.jpg").copy(latitude = 52.521, longitude = 13.406),
            remotePhoto(2, party + HOUR, "/Photos/munich.jpg").copy(latitude = 48.14, longitude = 11.58),
            remotePhoto(3, party + HOUR, "/Photos/nowhere.jpg"),
        )
        sync.sync(account, SyncReason.SYNC_NOW)
    }

    @Test
    fun photosOfADayTheFamilyFolderHasAreSuggested() = runTest {
        seedParty()
        val library = library(backgroundScope)
        library.update(account) { it.copy(folder = family) }

        val suggestions = library.state(account.id).value.suggestions
        assertEquals(listOf(1L), suggestions.single().fileIds)
        assertTrue(suggestions.single().reason is FamilySuggestion.Reason.SharedDay)
        assertEquals(listOf(family), library.sharedFolders(account))
    }

    @Test
    fun movingTakesANewNameWhenTheOldOneIsTakenAndIsRemembered() = runTest {
        seedParty()
        val library = library(backgroundScope)
        library.update(account) { it.copy(folder = family) }
        files.taken += "/Family/near.jpg"
        val suggestion = library.state(account.id).value.suggestions.single()

        val failed = library.apply(account, FamilyAction.MOVE, library.items(account.id, suggestion))

        assertEquals(0, failed)
        assertEquals(listOf("/Photos/near.jpg" to "/Family/near 2.jpg"), files.moves)
        assertTrue(library.state(account.id).value.suggestions.isEmpty())
        library.refresh(account, force = true)
        assertTrue("moved photos are not suggested again", library.state(account.id).value.suggestions.isEmpty())
    }

    @Test
    fun copyingKeepsThePhoto() = runTest {
        seedParty()
        val library = library(backgroundScope)
        library.update(account) { it.copy(folder = family, copies = true) }
        val suggestion = library.state(account.id).value.suggestions.single()

        library.apply(account, FamilyAction.COPY, library.items(account.id, suggestion))

        assertEquals(listOf("/Photos/near.jpg" to "/Family/near.jpg"), files.copies)
        assertTrue(files.moves.isEmpty())
    }

    @Test
    fun dismissedPhotosComeBackOnlyWhenAskedOrWithAnotherFolder() = runTest {
        seedParty()
        val library = library(backgroundScope)
        library.update(account) { it.copy(folder = family) }
        library.dismiss(account.id, listOf(1L))
        library.refresh(account, force = true)
        assertTrue(library.state(account.id).value.suggestions.isEmpty())
        assertEquals(1, library.dismissedCount(account.id).first())

        library.showDismissedAgain(account)
        assertEquals(listOf(1L), library.state(account.id).value.suggestions.single().fileIds)

        library.dismiss(account.id, listOf(1L))
        library.update(account) { it.copy(folder = family.copy(path = "/Family 2")) }
        assertEquals("another folder starts over", 0, library.dismissedCount(account.id).first())
        library.turnOff(account)
        assertTrue(library.state(account.id).value.suggestions.isEmpty())
        assertEquals(null, library.settings(account.id).first().folder)
    }

    @Test
    fun theFamilyFolderIsInTheLibraryWhenBelowATimelineFolder() = runTest {
        val library = library(backgroundScope)
        assertEquals(false, library.inLibrary(account.id, "/Family").first())
        assertEquals(true, library.inLibrary(account.id, "/Photos/Family").first())
    }

    private companion object {
        const val BASE = 1_779_969_600L // noon UTC, so the photos share a day in any nearby zone
        const val HOUR = 3600L
    }
}
