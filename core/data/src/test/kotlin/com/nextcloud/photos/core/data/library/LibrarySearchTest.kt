/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibrarySearchTest {
    private val account = AccountId("search-test")
    private lateinit var databases: LibraryDatabases
    private lateinit var repository: LibraryRepository

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        repository = LibraryRepository(databases)
        databases.get(account).mediaDao().upsert(
            listOf(
                remotePhoto(1, path = "/Photos/Lisbon/2024/IMG_0001.jpg").toEntityForTest(),
                remotePhoto(2, path = "/Photos/Berlin/IMG_0002.jpg").toEntityForTest().copy(place = "Kreuzberg"),
                remotePhoto(
                    3,
                    path = "/Photos/Lisbon/tram.jpg",
                    hidden = true,
                    mimeType = "video/quicktime",
                ).toEntityForTest(),
            ),
        )
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account) }

    @Test
    fun wordsMatchTheStartOfWordsInPathPlaceAndName() = runTest {
        assertEquals(listOf(1L), repository.search(account, "lisb").map { it.fileId })
        assertEquals(listOf(2L), repository.search(account, "kreuz").map { it.fileId })
        assertEquals(listOf(1L), repository.search(account, "lisbon 2024").map { it.fileId })
        assertEquals(emptyList<Long>(), repository.search(account, "madrid"))
    }

    @Test
    fun punctuationIsIgnoredAndBlankFindsNothing() = runTest {
        assertEquals(listOf(2L), repository.search(account, "berlin\"*").map { it.fileId })
        assertEquals(emptyList<Long>(), repository.search(account, "   "))
    }
}
