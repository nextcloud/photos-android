/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.search

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.nextcloud.photos.core.data.library.SyncReason
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.testing.remotePhoto
import com.nextcloud.photos.feature.library.LibraryTestEnvironment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Search's no-results state and offline banner (SPEC §6.3). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class SearchViewModelTest {
    private val env = LibraryTestEnvironment()
    private val store = ViewModelStore()
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        account = env.signIn()
        env.server.put(
            remotePhoto(1, path = "/Photos/Lisbon/IMG_1.jpg"),
            remotePhoto(2, path = "/Photos/Porto/IMG_2.jpg"),
        )
        env.sync.sync(account, SyncReason.LAUNCH)
    }

    @After
    fun tearDown() = runTest {
        store.clear()
        env.cleanUp(account)
        Dispatchers.resetMain()
    }

    private fun viewModel(): SearchViewModel = ViewModelProvider(
        store,
        viewModelFactory { initializer { SearchViewModel(env.accounts, env.repository, env.network) } },
    )[SearchViewModel::class.java]

    private suspend fun ReceiveTurbine<SearchUiState>.awaitUntil(
        predicate: (SearchUiState) -> Boolean,
    ): SearchUiState {
        while (true) {
            val state = awaitItem()
            if (predicate(state)) return state
        }
    }

    @Test
    fun unknownWordEndsInNoResults() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            viewModel.setQuery("lisbon")
            val found = awaitUntil { it.searched && it.query == "lisbon" }
            assertFalse(found.noResults)
            assertEquals(1, found.results.count { it is com.nextcloud.photos.core.domain.timeline.GridItem.Photo })

            viewModel.setQuery("madrid")
            assertTrue(awaitUntil { it.searched && it.query == "madrid" }.noResults)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun offlineKeepsSearchingTheIndexOnTheDevice() = runTest {
        env.network.online.value = false
        val viewModel = viewModel()
        viewModel.state.test {
            viewModel.setQuery("porto")
            val state = awaitUntil { it.searched }
            assertFalse(state.online)
            assertFalse(state.noResults)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
