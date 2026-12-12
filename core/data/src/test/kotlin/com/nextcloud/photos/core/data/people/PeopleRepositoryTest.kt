/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.people

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.FaceBox
import com.nextcloud.photos.core.model.NameProblem
import com.nextcloud.photos.core.model.People
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.people.RemoteDetection
import com.nextcloud.photos.core.network.people.isNoAccess
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeFileOperations
import com.nextcloud.photos.core.testing.FakePeopleService
import com.nextcloud.photos.core.testing.FakeTagService
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/** People from Recognize kept in the library database (SPEC §7.9): listed, opened offline, renamed, merged… */
@RunWith(AndroidJUnit4::class)
class PeopleRepositoryTest {
    private val service = FakePeopleService()
    private val accounts = FakeAccountRepository()
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneId.of("UTC")

        override fun withZone(zone: ZoneId?): Clock = this

        override fun instant(): Instant = Instant.parse("2026-12-08T10:00:00Z")
    }
    private lateinit var databases: LibraryDatabases
    private lateinit var people: PeopleRepository
    private lateinit var library: LibraryRepository
    private lateinit var outbox: Outbox
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        val credentials = AccountCredentialsProvider(accounts)
        people = PeopleRepository(databases, credentials, service, clock)
        library = LibraryRepository(databases)
        outbox = Outbox(databases, credentials, FakeFileOperations(), FakeAlbumService(), { }, clock, FakeTagService())
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private suspend fun index(vararg fileIds: Long) {
        databases.get(account.id).mediaDao().upsert(fileIds.map { remotePhoto(it).toEntityForTest() })
    }

    private suspend fun idOf(name: String): Long = people.people(account.id).first().first { it.name == name }.id

    @Test
    fun theListHasPeopleMostPhotosFirstWithFaceCoversAndUnnamedOnes() = runTest {
        index(1)
        service.put("Anna", remotePhoto(1))
        service.put("", remotePhoto(2), remotePhoto(3))

        people.refreshList(account)

        val list = people.people(account.id).first()
        assertEquals(listOf("2", "Anna"), list.map { it.name })
        assertTrue(list[0].unnamed)
        assertFalse(list[1].unnamed)
        // Anna's cover is in the index: its version goes along for the preview cache, the face for the crop.
        val cover = list[1].cover!!
        assertEquals(1L, cover.fileId)
        assertEquals(0.4, cover.box!!.x, 0.0)
        // Offline the list stays.
        service.failure = NetworkFailure.UNREACHABLE
        runCatching { people.refreshList(account) }
        assertEquals(2, people.people(account.id).first().size)
    }

    @Test
    fun aServerWithoutKeyIsNoAccess() = runTest {
        service.noAccess = true
        try {
            people.refreshList(account)
            fail("Expected no access")
        } catch (e: NetworkException) {
            assertTrue(e.isNoAccess)
        }
    }

    @Test
    fun aPersonsPhotosComeFromAnyFolderOncePerPhotoAndShowOffline() = runTest {
        index(1)
        val outside = remotePhoto(5, path = "/Other/IMG_5.jpg")
        val anna = service.put("Anna", remotePhoto(1), outside, remotePhoto(6, path = "/.archive/Photos/IMG_6.jpg"))
        // Two faces of Anna in one photo.
        service.faces.getValue(anna) += service.face(outside)
        people.refreshList(account)
        assertFalse(people.contentFetched(account.id, anna).first())

        people.refreshContent(account, anna)

        val grid = library.personTimeline(account.id, anna).first()
        assertEquals(listOf(5L, 1L), grid.map { it.fileId })
        assertTrue(people.contentFetched(account.id, anna).first())
        // A photo outside the timeline opens in the viewer.
        assertEquals("/Other/IMG_5.jpg", library.item(account.id, 5).first()?.path)
        service.failure = NetworkFailure.UNREACHABLE
        runCatching { people.refreshContent(account, anna) }
        assertEquals(2, library.personTimeline(account.id, anna).first().size)
    }

    @Test
    fun hiddenStaysOnThisDeviceAcrossRefreshes() = runTest {
        service.put("Anna", remotePhoto(1))
        people.refreshList(account)
        val anna = idOf("Anna")

        people.setHidden(account.id, anna, hidden = true)
        people.refreshList(account)

        assertTrue(people.people(account.id).first().single().hidden)
        assertEquals(listOf("people", "people"), service.requests)
    }

    @Test
    fun renameKeepsThePersonAndRefusesBadOrTakenNames() = runTest {
        service.put("Anna", remotePhoto(1))
        service.put("", remotePhoto(2))
        people.refreshList(account)
        val unnamed = idOf("2")

        people.rename(account, unnamed, "  Bob ")

        assertEquals("Bob", people.person(account.id, unnamed).first()?.name)
        assertEquals("rename 2 Bob", service.requests.last())
        for ((name, problem) in listOf(
            "" to NameProblem.EMPTY,
            "42" to NameProblem.DIGITS,
            "anna" to NameProblem.TAKEN,
        )) {
            try {
                people.rename(account, unnamed, name)
                fail("Expected $problem")
            } catch (e: PersonNameException) {
                assertEquals(problem, e.problem)
            }
        }
        // Nothing of that was sent.
        assertEquals("rename 2 Bob", service.requests.last())
    }

    @Test
    fun aNameTakenOnTheServerIsTaken() = runTest {
        service.put("Anna", remotePhoto(1))
        people.refreshList(account)
        // Someone named another person "Carla" on the web meanwhile.
        service.put("Carla", remotePhoto(2))

        try {
            people.rename(account, idOf("Anna"), "Carla")
            fail("Expected taken")
        } catch (e: PersonNameException) {
            assertEquals(NameProblem.TAKEN, e.problem)
        }
    }

    @Test
    fun mergeMovesEveryFaceThenDeletesThePerson() = runTest {
        val anna = service.put("Anna", remotePhoto(1))
        val other = service.put("", remotePhoto(2), remotePhoto(3))
        people.refreshList(account)
        people.refreshContent(account, other)

        people.merge(account, other, anna)

        val list = people.people(account.id).first()
        assertEquals(listOf("Anna"), list.map { it.name })
        assertEquals(3, list.single().count)
        assertEquals(setOf(2L, 3L), library.personTimeline(account.id, anna).first().map { it.fileId }.toSet())
        assertTrue(service.requests.contains("delete 2"))
        assertEquals(2, service.requests.count { it.startsWith("move ") && it.endsWith(" 2 Anna") })
    }

    @Test
    fun notThisPersonTakesTheFacesOfThePhotos() = runTest {
        val anna = service.put("Anna", remotePhoto(1), remotePhoto(2))
        people.refreshList(account)
        people.refreshContent(account, anna)

        val removed = people.removeFromPerson(account, anna, listOf(2L))

        assertEquals(1, removed)
        assertEquals(listOf(1L), library.personTimeline(account.id, anna).first().map { it.fileId })
        assertEquals(1, people.person(account.id, anna).first()?.count)
        assertEquals("remove Anna 2-IMG_2.jpg", service.requests.last { it.startsWith("remove") })
    }

    @Test
    fun movingToANewPersonCreatesThemFirst() = runTest {
        val anna = service.put("Anna", remotePhoto(1), remotePhoto(2))
        people.refreshList(account)
        people.refreshContent(account, anna)

        val moved = people.moveToPerson(account, anna, listOf(2L), to = null, newName = "Carla")

        assertEquals(1, moved)
        assertTrue(service.requests.contains("create Carla"))
        assertEquals(listOf("Anna", "Carla"), people.people(account.id).first().map { it.name }.sorted())
        assertEquals(listOf(1L), library.personTimeline(account.id, anna).first().map { it.fileId })
    }

    @Test
    fun removingAPersonKeepsThePhotos() = runTest {
        index(1)
        val anna = service.put("Anna", remotePhoto(1))
        people.refreshList(account)
        people.refreshContent(account, anna)

        people.delete(account, anna)

        assertTrue(people.people(account.id).first().isEmpty())
        assertNull(people.person(account.id, anna).first())
        assertEquals(1L, library.item(account.id, 1).first()?.fileId)
    }

    @Test
    fun deletingAPhotoOnlyKnownFromAPersonCanBeUndone() = runTest {
        val anna = service.put("Anna", remotePhoto(5, path = "/Other/IMG_5.jpg"))
        people.refreshList(account)
        people.refreshContent(account, anna)

        val pending = outbox.delete(account.id, listOf(5L))
        assertTrue(library.personTimeline(account.id, anna).first().isEmpty())

        outbox.undo(pending)
        assertEquals(listOf(5L), library.personTimeline(account.id, anna).first().map { it.fileId })
    }

    @Test
    fun aDeepLinkFindsThePersonByName() = runTest {
        service.put("Anna Example", remotePhoto(1))
        people.refreshList(account)

        assertEquals("Anna Example", people.named(account.id, "Anna Example")?.name)
        assertNull(people.named(account.id, "Nobody"))
    }

    @Test
    fun unassignedFacesShowOfflineAndStayWhenTheListChanges() = runTest {
        val anna = service.put("Anna", remotePhoto(1))
        service.unassigned += service.face(remotePhoto(7, path = "/Other/IMG_7.jpg"))
        service.unassigned += service.face(remotePhoto(8))
        people.refreshList(account)
        assertFalse(people.contentFetched(account.id, People.UNASSIGNED_ID).first())

        people.refreshContent(account, People.UNASSIGNED_ID)

        assertTrue(service.requests.contains("faces unassigned"))
        val grid = library.personTimeline(account.id, People.UNASSIGNED_ID).first()
        assertEquals(setOf(7L, 8L), grid.map { it.fileId }.toSet())
        assertTrue(people.contentFetched(account.id, People.UNASSIGNED_ID).first())
        // Nobody's faces are no person: the list does not have them, and reading it again keeps them.
        assertEquals(listOf(anna), people.people(account.id).first().map { it.id })
        people.refreshList(account)
        assertEquals(2, library.personTimeline(account.id, People.UNASSIGNED_ID).first().size)
    }

    @Test
    fun assigningUnassignedFacesMovesThemToAPersonOrANewOne() = runTest {
        val anna = service.put("Anna", remotePhoto(1))
        service.unassigned += service.face(remotePhoto(7))
        service.unassigned += service.face(remotePhoto(8))
        people.refreshList(account)
        people.refreshContent(account, People.UNASSIGNED_ID)

        val assigned = people.moveToPerson(account, People.UNASSIGNED_ID, listOf(7L), to = anna, newName = null)

        assertEquals(1, assigned)
        assertTrue(service.requests.any { it.startsWith("move ") && it.endsWith(" unassigned Anna") })
        assertEquals(listOf(8L), library.personTimeline(account.id, People.UNASSIGNED_ID).first().map { it.fileId })
        assertEquals(2, people.person(account.id, anna).first()?.count)

        people.moveToPerson(account, People.UNASSIGNED_ID, listOf(8L), to = null, newName = "Carla")

        assertTrue(service.requests.contains("create Carla"))
        assertTrue(library.personTimeline(account.id, People.UNASSIGNED_ID).first().isEmpty())
        assertEquals(listOf("Anna", "Carla"), people.people(account.id).first().map { it.name }.sorted())
    }

    @Test
    fun theFacesOfAPhotoHaveTheNamesKnownHereLeftToRight() = runTest {
        val anna = service.put("Anna", remotePhoto(1))
        val unnamed = service.put("", remotePhoto(2))
        people.refreshList(account)
        people.rename(account, anna, "Anna Example")
        service.detections["/Photos/IMG_1.jpg"] = listOf(
            RemoteDetection(unnamed, unnamed.toString(), FaceBox(0.6, 0.1, 0.1, 0.1)),
            RemoteDetection(null, null, FaceBox(0.9, 0.1, 0.1, 0.1)),
            RemoteDetection(anna, "Anna", FaceBox(0.1, 0.1, 0.1, 0.1)),
        )
        index(1)
        val item = library.item(account.id, 1).first()!!

        val faces = people.faces(account, item)

        assertEquals(listOf(anna, unnamed, null), faces.map { it.personId })
        assertEquals(listOf("Anna Example", null, null), faces.map { it.name })
    }
}
