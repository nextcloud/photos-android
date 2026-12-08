/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.tags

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
import com.nextcloud.photos.core.model.Tag
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.tags.RemoteTag
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeFileOperations
import com.nextcloud.photos.core.testing.FakeTagService
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/** Tags kept in the library database (SPEC §7.10): listed, opened, given and taken offline first, found in search. */
@RunWith(AndroidJUnit4::class)
class TagRepositoryTest {
    private val service = FakeTagService()
    private val accounts = FakeAccountRepository()
    private val files = FakeFileOperations()
    private var now = Instant.parse("2026-12-08T10:00:00Z")
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneId.of("UTC")

        override fun withZone(zone: ZoneId?): Clock = this

        override fun instant(): Instant = now
    }
    private lateinit var databases: LibraryDatabases
    private lateinit var tags: TagRepository
    private lateinit var library: LibraryRepository
    private lateinit var outbox: Outbox
    private lateinit var account: Account

    private val beach = RemoteTag(1, "Beach")
    private val dog = RemoteTag(2, "Dog", userAssignable = false, canAssign = false)

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        val credentials = AccountCredentialsProvider(accounts)
        outbox = Outbox(databases, credentials, files, FakeAlbumService(), { }, clock, service)
        tags = TagRepository(databases, credentials, service, outbox, clock)
        library = LibraryRepository(databases)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private suspend fun index(vararg fileIds: Long) {
        databases.get(account.id).mediaDao().upsert(
            fileIds.map { remotePhoto(it, path = "/Photos/Holiday/IMG_$it.jpg").toEntityForTest() },
        )
    }

    @Test
    fun theListHasTheTagsOnPhotosWithCountsAndCovers() = runTest {
        index(1)
        service.put(beach, remotePhoto(1), remotePhoto(2, path = "/Other/IMG_2.jpg"))
        service.put(dog, remotePhoto(2, path = "/Other/IMG_2.jpg"))
        service.put(RemoteTag(3, "Unused"))

        tags.refreshList(account)

        val list = tags.inUse(account.id).first()
        assertEquals(listOf("Beach", "Dog"), list.map { it.name })
        assertEquals(2, list[0].count)
        // The cover is known in the index: its version goes along for the preview cache.
        assertEquals(2L, list[0].cover?.fileId)
        assertEquals("", list[0].cover?.etag)
        assertFalse(list[1].editable)
        // Offline the list stays.
        service.failure = NetworkFailure.UNREACHABLE
        runCatching { tags.refreshList(account) }
        assertEquals(2, tags.inUse(account.id).first().size)
    }

    @Test
    fun aTagsPhotosComeFromAnyFolderAndShowOffline() = runTest {
        index(1)
        service.put(
            beach,
            remotePhoto(1),
            remotePhoto(2, path = "/Other/IMG_2.jpg"),
            remotePhoto(3, path = "/Docs/notes.txt", mimeType = "text/plain"),
            remotePhoto(4, path = "/.archive/Photos/IMG_4.jpg"),
        )
        tags.refreshList(account)

        tags.refreshContent(account, 1)

        assertEquals(listOf(2L, 1L), library.tagTimeline(account.id, 1).first().map { it.fileId })
        assertTrue(tags.contentFetched(account.id, 1).first())
        // A photo outside the timeline opens in the viewer.
        assertEquals("/Other/IMG_2.jpg", library.item(account.id, 2).first()?.path)
        service.failure = NetworkFailure.UNREACHABLE
        runCatching { tags.refreshContent(account, 1) }
        assertEquals(2, library.tagTimeline(account.id, 1).first().size)
    }

    @Test
    fun givingATagShowsAtOnceAndReachesTheServerThroughTheOutbox() = runTest {
        index(1, 2)
        service.put(beach)
        val tag = Tag(1, "Beach")

        assertEquals(2, tags.setTag(account.id, listOf(1, 2), tag, assign = true))

        assertEquals(listOf("Beach"), tags.tagsOf(account.id, 1).first().map { it.name })
        assertEquals(setOf(1L, 2L), library.tagTimeline(account.id, 1).first().map { it.fileId }.toSet())
        assertEquals(setOf(1L, 2L), library.search(account.id, "beac").map { it.fileId }.toSet())
        assertTrue(service.members[1].orEmpty().isEmpty())
        outbox.run(account)
        assertEquals(setOf(1L, 2L), service.members[1])
        // Again: nothing to do.
        assertEquals(0, tags.setTag(account.id, listOf(1, 2), tag, assign = true))
    }

    @Test
    fun takingATagAwayLeavesTheTagsGrid() = runTest {
        service.put(beach, remotePhoto(5, path = "/Other/IMG_5.jpg"))
        tags.refreshContent(account, 1)

        tags.setTag(account.id, listOf(5), Tag(1, "Beach"), assign = false)

        assertTrue(library.tagTimeline(account.id, 1).first().isEmpty())
        // A listing read before the removal reached the server keeps it removed.
        tags.refreshContent(account, 1)
        assertTrue(library.tagTimeline(account.id, 1).first().isEmpty())
        outbox.run(account)
        assertTrue(service.members[1].orEmpty().isEmpty())
    }

    @Test
    fun aRefusedChangeIsUndone() = runTest {
        service.put(beach, remotePhoto(5, path = "/Other/IMG_5.jpg"))
        tags.refreshContent(account, 1)
        service.forbidden += 1L

        tags.setTag(account.id, listOf(5), Tag(1, "Beach"), assign = false)
        outbox.run(account)

        assertEquals(listOf(5L), library.tagTimeline(account.id, 1).first().map { it.fileId })
        assertEquals(listOf("Beach"), tags.tagsOf(account.id, 5).first().map { it.name })
    }

    @Test
    fun searchFindsPhotosByTheStartOfAnyWordOfATag() = runTest {
        index(1, 2)
        tags.setTag(account.id, listOf(1), Tag(1, "Summer beach"), assign = true)

        assertEquals(listOf(1L), library.search(account.id, "beach").map { it.fileId })
        assertEquals(listOf(1L), library.search(account.id, "summ").map { it.fileId })
        // Every word must match: one the tag, one the folder.
        assertEquals(listOf(1L), library.search(account.id, "beach holiday").map { it.fileId })
        assertTrue(library.search(account.id, "each").isEmpty())
        assertEquals(setOf(1L, 2L), library.search(account.id, "holiday").map { it.fileId }.toSet())
    }

    @Test
    fun thePickerOffersAssignableTagsAndWorksOffline() = runTest {
        service.put(beach)
        service.put(dog)
        service.put(RemoteTag(3, "Team", canAssign = false))

        val online = tags.pickerTags(account)

        assertFalse(online.offline)
        assertEquals(listOf("Beach", "Team"), online.tags.map { it.name })
        assertFalse(online.tags[1].editable)
        service.failure = NetworkFailure.UNREACHABLE
        val offline = tags.pickerTags(account)
        assertTrue(offline.offline)
        assertEquals(listOf("Beach", "Team"), offline.tags.map { it.name })
    }

    @Test
    fun tagsDeletedOnTheServerAreForgotten() = runTest {
        service.put(beach)
        service.put(RemoteTag(4, "Old"))
        tags.pickerTags(account)
        service.tags.remove(4L)

        assertEquals(listOf("Beach"), tags.pickerTags(account).tags.map { it.name })
    }

    @Test
    fun countsAskTheServerForAFewPhotos() = runTest {
        service.put(beach, remotePhoto(1), remotePhoto(2))
        service.put(RemoteTag(3, "Trip"), remotePhoto(2))

        val counts = tags.counts(account, listOf(1, 2))

        assertEquals(mapOf(1L to 2, 3L to 1), counts)
        assertTrue("tagsOf 1" in service.requests)
    }

    @Test
    fun creatingATagReusesOneOfTheSameName() = runTest {
        service.put(beach)

        val created = tags.create(account, " Sunset ")
        val existing = tags.create(account, "beach")

        assertEquals("Sunset", created.name)
        assertEquals(1L, existing.id)
        assertTrue(tags.pickerTags(account).tags.any { it.name == "Sunset" })
    }

    @Test
    fun membersAreReadWhenTheCountChangesOrOnceADay() = runTest {
        index(1, 2)
        service.put(beach, remotePhoto(1))

        assertEquals(1, tags.refreshMembers(account))
        assertEquals(listOf(1L), library.search(account.id, "beach").map { it.fileId })
        // Unchanged: nothing read again.
        assertEquals(0, tags.refreshMembers(account))
        service.members[1L]!! += 2L
        service.photos[2L] = remotePhoto(2)
        assertEquals(1, tags.refreshMembers(account))
        assertEquals(setOf(1L, 2L), library.search(account.id, "beach").map { it.fileId }.toSet())
        now = now.plusSeconds(DAY_SECONDS)
        assertEquals(1, tags.refreshMembers(account))
    }

    @Test
    fun membersAreNotReadWhileChangesWait() = runTest {
        index(1)
        service.put(beach)
        tags.setTag(account.id, listOf(1), Tag(1, "Beach"), assign = true)

        assertEquals(0, tags.refreshMembers(account))
        assertEquals(listOf(1L), library.search(account.id, "beach").map { it.fileId })
    }

    private companion object {
        const val DAY_SECONDS = 24 * 60 * 60L
    }
}
