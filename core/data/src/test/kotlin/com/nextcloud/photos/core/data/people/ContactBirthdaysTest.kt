/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.people

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.albums.AlbumCoverStore
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.data.memories.MemoriesRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.ContactBirthday
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.contacts.ContactsService
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakePeopleService
import com.nextcloud.photos.core.testing.FakeSharedFileService
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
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
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Birthdays from Contacts (SPEC §7.9, as iOS §22.3): read once a day, matched, as memories, deleted when off. */
@RunWith(AndroidJUnit4::class)
class ContactBirthdaysTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val accounts = FakeAccountRepository()
    private val people = FakePeopleService()
    private var now = Instant.parse("2026-04-20T10:00:00Z")
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = fixed(now, zone)
        override fun instant(): Instant = now
    }
    private val contacts = mutableListOf(
        ContactBirthday("a", "Anna Schmidt", "Anna", month = 4, day = 12, year = 2018),
        ContactBirthday("z", "Zoe", month = 1, day = 2),
    )
    private var reads = 0
    private var failure: NetworkFailure? = null
    private val service = ContactsService {
        reads++
        failure?.let { throw NetworkException(it) }
        contacts.toList()
    }
    private var reschedules = 0
    private lateinit var databases: LibraryDatabases
    private lateinit var peopleRepository: PeopleRepository
    private lateinit var memories: MemoriesRepository
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        val credentials = AccountCredentialsProvider(accounts)
        peopleRepository = PeopleRepository(databases, credentials, people, clock)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private fun birthdays(scope: CoroutineScope): ContactBirthdays {
        val file = File(temp.root, "birthdays-${System.nanoTime()}.preferences_pb")
        val birthdays = ContactBirthdays(
            PreferenceDataStoreFactory.create(scope = scope) { file },
            databases,
            accounts,
            AccountCredentialsProvider(accounts),
            service,
            peopleRepository,
            { reschedules++ },
            clock,
            scope,
        )
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val credentials = AccountCredentialsProvider(accounts)
        val covers = AlbumCoverStore(AccountStorage(context), databases, credentials, FakeSharedFileService(), clock)
        val albums = AlbumRepository(databases, credentials, FakeAlbumService(), { }, clock, covers)
        memories = MemoriesRepository(databases, LibraryRepository(databases), albums, clock, birthdays)
        return birthdays
    }

    private fun at(y: Int, m: Int, d: Int): Long = LocalDateTime.of(y, m, d, 12, 0).toEpochSecond(ZoneOffset.UTC)

    /** Anna (a named person) with photos around her birthday in three years, in the index. */
    private suspend fun annaWithPhotos() {
        val photos =
            listOf(remotePhoto(1, at(2024, 4, 12)), remotePhoto(2, at(2025, 4, 13)), remotePhoto(3, at(2026, 4, 10)))
        databases.get(account.id).mediaDao().upsert(photos.map { it.toEntityForTest() })
        people.put("Anna", *photos.toTypedArray())
        people.put("", remotePhoto(4, at(2026, 1, 2)))
        peopleRepository.refreshList(account)
    }

    @Test
    fun birthdaysAreReadOnceADayMatchedAndBecomeMemories() = runTest {
        annaWithPhotos()
        val birthdays = birthdays(backgroundScope)

        birthdays.refreshIfDue(account)

        assertEquals(1, reads)
        val matched = birthdays.personBirthdays(account.id).first()
        assertEquals(listOf("Anna"), matched.map { it.person })
        // Anna's photos were read for her memory, as she was never opened.
        assertTrue(people.requests.contains("faces Anna"))
        val snapshot = memories.memories(account.id, ZoneOffset.UTC).first()
        val memory = snapshot.birthdays.single().memory
        assertEquals(MemoryKind.Birthday("Anna"), memory.kind)
        assertEquals(listOf(1L, 2L, 3L), memory.items)
        assertEquals(memory, snapshot.find("birthday-a"))
        assertTrue(snapshot.strip.none { it.kind is MemoryKind.Birthday })
        assertTrue(reschedules > 0)
        // Not again within a day; a day later again.
        birthdays.refreshIfDue(account)
        assertEquals(1, reads)
        now = now.plusSeconds(ContactBirthdays.REFRESH_INTERVAL_MS / MILLIS)
        birthdays.refreshIfDue(account)
        assertEquals(2, reads)
    }

    @Test
    fun aServerWithoutContactsShowsNothing() = runTest {
        annaWithPhotos()
        failure = NetworkFailure.OTHER
        val birthdays = birthdays(backgroundScope)

        birthdays.refreshIfDue(account)

        assertTrue(birthdays.personBirthdays(account.id).first().isEmpty())
        assertTrue(memories.memories(account.id, ZoneOffset.UTC).first().birthdays.isEmpty())
    }

    @Test
    fun turningItOffDeletesTheBirthdays() = runTest {
        annaWithPhotos()
        val birthdays = birthdays(backgroundScope)
        birthdays.refreshIfDue(account)

        birthdays.setEnabled(false)

        assertTrue(databases.get(account.id).contactBirthdayDao().all().isEmpty())
        assertTrue(birthdays.personBirthdays(account.id).first().isEmpty())
        birthdays.refreshIfDue(account)
        assertEquals(1, reads)
        // On again: read at once.
        birthdays.setEnabled(true)
        assertEquals(2, reads)
        assertEquals(listOf("Anna"), birthdays.personBirthdays(account.id).first().map { it.person })
    }

    private companion object {
        const val MILLIS = 1000L
    }
}
