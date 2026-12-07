/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.albums

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AlbumCollaborator
import com.nextcloud.photos.core.model.AlbumCollaborator.Type
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeSharedFileService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock

/** Sharing own albums (SH-1, SH-2): read, change by difference, link token read back. */
@RunWith(AndroidJUnit4::class)
class AlbumSharingRepositoryTest {
    private val server = FakeAlbumService()
    private val accounts = FakeAccountRepository()
    private val bob = AlbumCollaborator("bob", "Bob", Type.USER)
    private val anna = AlbumCollaborator("anna", "Anna", Type.USER)
    private val family = AlbumCollaborator("family", "Family", Type.GROUP)
    private lateinit var databases: LibraryDatabases
    private lateinit var albums: AlbumRepository
    private lateinit var sharing: AlbumSharingRepository
    private lateinit var account: Account
    private var albumId = 0L

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        val credentials = AccountCredentialsProvider(accounts)
        albums = AlbumRepository(
            databases,
            credentials,
            server,
            { },
            Clock.systemUTC(),
            AlbumCoverStore(
                AccountStorage(context),
                databases,
                credentials,
                FakeSharedFileService(),
                Clock.systemUTC(),
            ),
        )
        sharing = AlbumSharingRepository(databases, credentials, server, albums)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        server.sharees = listOf(bob, anna, family)
        server.albums["Lisbon"] = mutableListOf()
        albums.refresh(account)
        albumId = albums.albums(account.id).first().single().id
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    @Test
    fun addsPeopleAndALinkAndReadsTheTokenBack() = runTest {
        val shared = sharing.update(account, albumId, emptyList(), listOf(bob, AlbumCollaborator.newLink()))

        assertEquals(listOf(bob), shared.people)
        assertEquals(server.nextLinkToken, shared.linkToken)
        assertEquals(shared, sharing.load(account, albumId))
    }

    @Test
    fun keepsWhatWasSharedElsewhereMeanwhile() = runTest {
        server.collaborators["Lisbon"] = listOf(bob, anna)

        val shared = sharing.update(account, albumId, base = listOf(bob), desired = listOf(family))

        assertEquals(listOf(anna, family), shared.collaborators)
    }

    @Test
    fun removesTheLink() = runTest {
        sharing.update(account, albumId, emptyList(), listOf(AlbumCollaborator.newLink()))
        val withLink = sharing.load(account, albumId)

        val shared = sharing.update(account, albumId, withLink.collaborators, emptyList())

        assertNull(shared.linkToken)
        assertTrue(server.collaborators.getValue("Lisbon").isEmpty())
    }

    @Test
    fun anAlbumWaitingToSyncCannotBeShared() = runTest {
        val created = albums.create(account.id, "New")
        albums.rename(account.id, albumId, "Porto")

        assertNull(sharing.remoteName(account.id, created))
        assertNull(sharing.remoteName(account.id, albumId))
    }

    @Test
    fun searchesTheServer() = runTest {
        assertEquals(listOf(family), sharing.search(account, "fam"))
    }

    @Test
    fun theHeaderSeesWhatTheListingAndTheSheetSaw() = runTest {
        server.collaborators["Lisbon"] = listOf(bob)
        albums.refresh(account)
        assertEquals(listOf(bob), albums.sharing(account.id, albumId).first()?.people)

        sharing.update(account, albumId, listOf(bob), listOf(bob, family, AlbumCollaborator.newLink()))

        val seen = albums.sharing(account.id, albumId).first()
        assertEquals(listOf(bob, family), seen?.people)
        assertEquals(server.nextLinkToken, seen?.linkToken)
    }
}
