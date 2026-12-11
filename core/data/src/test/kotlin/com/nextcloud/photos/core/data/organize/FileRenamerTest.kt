/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.organize

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MetadataProblem
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeFileOperations
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Batch rename (SPEC §7.16, as iOS `SessionModel.rename`): MOVE with If-Match, Live Photo videos, the index, Undo. */
@RunWith(AndroidJUnit4::class)
class FileRenamerTest {
    private val files = FakeFileOperations()
    private val accounts = FakeAccountRepository()
    private lateinit var databases: LibraryDatabases
    private lateinit var renamer: FileRenamer
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        val live = remotePhoto(3, path = "/Photos/Trip/IMG_3.heic", livePhotoPeer = 4)
        val video =
            remotePhoto(
                4,
                path = "/Photos/Trip/IMG_3.mov",
                mimeType = "video/quicktime",
                hidden = true,
                livePhotoPeer = 3,
            )
        val readOnly = remotePhoto(5, path = "/Shared/IMG_5.jpg").copy(mountType = "shared", permissions = "RGDN")
        val nested = remotePhoto(6, path = "/Photos/Trip/Day 2/IMG_6.jpg")
        databases.get(account.id).mediaDao().upsert(
            listOf(
                remotePhoto(1, path = "/Photos/Trip/IMG_1.jpg"),
                remotePhoto(2, path = "/Photos/Trip/IMG_2.jpg"),
                live,
                video,
                readOnly,
                nested,
            )
                .map { it.toEntityForTest() },
        )
        renamer = FileRenamer(databases, LibraryRepository(databases), AccountCredentialsProvider(accounts), files)
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private val media get() = databases.get(account.id).mediaDao()

    @Test
    fun theFolderNamesAreTheIndexFilesDirectlyInIt() = runTest {
        val names = renamer.existingNames(account, setOf("/Photos/Trip", "/Nowhere"))

        assertEquals(setOf("IMG_1.jpg", "IMG_2.jpg", "IMG_3.heic", "IMG_3.mov"), names["/Photos/Trip"])
        assertEquals(emptySet<String>(), names["/Nowhere"])
    }

    @Test
    fun renamesWithIfMatchTheLivePhotoVideoFollowsAndUndoPutsItBack() = runTest {
        val progress = mutableListOf<Pair<Int, Int>>()
        val result = renamer.rename(account, mapOf(1L to "Rome 001.jpg", 3L to "Rome 002.heic")) { done, total ->
            progress += done to total
        }

        assertEquals(2, result.changed)
        assertTrue(result.problems.isEmpty())
        assertEquals(
            listOf(
                Triple("/Photos/Trip/IMG_1.jpg", "/Photos/Trip/Rome 001.jpg", "e1"),
                Triple("/Photos/Trip/IMG_3.heic", "/Photos/Trip/Rome 002.heic", "e3"),
                Triple("/Photos/Trip/IMG_3.mov", "/Photos/Trip/Rome 002.mov", "e4"),
            ),
            files.renames,
        )
        assertEquals(listOf(1 to 2, 2 to 2), progress)
        // The index follows at once.
        val rows = media.getAll(listOf(1, 3, 4)).associateBy { it.fileId }
        assertEquals("/Photos/Trip/Rome 001.jpg", rows.getValue(1).path)
        assertEquals("Rome 001.jpg", rows.getValue(1).name)
        assertEquals("Rome 002.mov", rows.getValue(4).name)
        assertEquals(mapOf(1L to "IMG_1.jpg", 3L to "IMG_3.heic", 4L to "IMG_3.mov"), result.undoNames)

        // Undo: every file gets its old name back, the video once.
        files.renames.clear()
        val undo = renamer.rename(account, result.undoNames)
        assertEquals(2, undo.changed)
        assertEquals(3, files.renames.size)
        assertEquals("IMG_3.mov", media.getAll(listOf(4)).single().name)
    }

    @Test
    fun whatCantBeRenamedIsNamedWithTheReason() = runTest {
        files.changedEtags += "e2"
        files.taken += "/Photos/Trip/Day 2/Taken.jpg"

        val result = renamer.rename(
            account,
            mapOf(1L to "IMG_1.jpg", 2L to "New.jpg", 5L to "Other.jpg", 6L to "Taken.jpg", 99L to "Gone.jpg"),
        )

        // The same name is no change; an unknown file is left out.
        assertEquals(0, result.changed)
        assertEquals(
            listOf(
                "IMG_2.jpg" to MetadataProblem.CHANGED_ON_SERVER,
                "IMG_5.jpg" to MetadataProblem.READ_ONLY,
                // Overwrite: F refuses a taken name with 412 too.
                "IMG_6.jpg" to MetadataProblem.CHANGED_ON_SERVER,
            ),
            result.problems,
        )
        assertEquals("IMG_2.jpg", media.getAll(listOf(2)).single().name)
    }

    @Test
    fun aConflictMeansTheNameIsTaken() = runTest {
        files.failure = NetworkException(NetworkFailure.OTHER, httpStatus = 409)

        val result = renamer.rename(account, mapOf(1L to "New.jpg"))

        assertEquals(listOf("IMG_1.jpg" to MetadataProblem.NAME_TAKEN), result.problems)
    }
}
