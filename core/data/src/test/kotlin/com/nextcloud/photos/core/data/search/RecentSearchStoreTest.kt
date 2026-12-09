/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.search

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.SearchFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Recent searches are kept per account in its folder and survive a new start of the app. */
@RunWith(AndroidJUnit4::class)
class RecentSearchStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val storage = AccountStorage(context)
    private val anna = AccountId("anna")
    private val ben = AccountId("ben")

    @After
    fun tearDown() {
        storage.filesDir(anna).deleteRecursively()
        storage.filesDir(ben).deleteRecursively()
    }

    @Test
    fun keptPerAccountAndReadAgainAfterARestart() = runTest {
        val store = RecentSearchStore(storage)
        store.add(anna, listOf(SearchFilter.Place("Lisbon")))
        store.add(anna, listOf(SearchFilter.Videos))
        store.add(ben, listOf(SearchFilter.Favorites))

        val restarted = RecentSearchStore(storage)
        assertEquals(
            listOf(listOf(SearchFilter.Videos), listOf(SearchFilter.Place("Lisbon"))),
            restarted.recents(anna).first().entries,
        )
        assertEquals(listOf(listOf(SearchFilter.Favorites)), restarted.recents(ben).first().entries)
    }

    @Test
    fun removeOneAndClearAll() = runTest {
        val store = RecentSearchStore(storage)
        store.add(anna, listOf(SearchFilter.Place("Lisbon")))
        store.add(anna, listOf(SearchFilter.Videos))
        store.remove(anna, listOf(SearchFilter.Place("Lisbon")))
        assertEquals(listOf(listOf(SearchFilter.Videos)), store.recents(anna).first().entries)
        val file = File(storage.filesDir(anna), "recent-searches.json")
        assertTrue(file.exists())
        store.clear(anna)
        assertTrue(store.recents(anna).first().isEmpty)
        assertFalse(file.exists())
    }
}
