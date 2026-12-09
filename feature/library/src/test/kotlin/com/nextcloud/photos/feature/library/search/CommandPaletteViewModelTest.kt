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
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.nextcloud.photos.core.data.library.SyncReason
import com.nextcloud.photos.core.domain.search.CommandPalette
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.SearchFilter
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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The command palette's entries from the index, its typed searches and its recent entries (SPEC §7.7). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class CommandPaletteViewModelTest {
    private val env = LibraryTestEnvironment()
    private val store = ViewModelStore()
    private lateinit var account: Account
    private val library = CommandPalette.Item(
        "go:library",
        "Library",
        CommandPalette.Kind.DESTINATION,
        CommandPalette.Action.Go("LIBRARY"),
    )

    @Before
    fun setUp() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        account = env.signIn()
        env.server.put(remotePhoto(1, path = "/Photos/Porto/IMG_1.jpg"), remotePhoto(2, mimeType = "video/mp4"))
        env.sync.sync(account, SyncReason.LAUNCH)
    }

    @After
    fun tearDown() = runTest {
        store.clear()
        env.cleanUp(account)
        Dispatchers.resetMain()
    }

    private fun viewModel(): CommandPaletteViewModel = ViewModelProvider(
        store,
        viewModelFactory {
            initializer {
                CommandPaletteViewModel(
                    env.accounts,
                    env.repository,
                    env.smartAlbums,
                    env.paletteRecents,
                    env.searchRequests,
                    env.sync,
                    ApplicationProvider.getApplicationContext(),
                )
            }
        },
    )[CommandPaletteViewModel::class.java]

    private suspend fun ReceiveTurbine<CommandPaletteUiState>.awaitUntil(
        predicate: (CommandPaletteUiState) -> Boolean,
    ): CommandPaletteUiState {
        while (true) {
            val state = awaitItem()
            if (predicate(state)) return state
        }
    }

    @Test
    fun aYearSearchesItAndIsRememberedFirst() = runTest {
        val viewModel = viewModel()
        viewModel.setFixed(listOf(library))
        viewModel.state.test {
            assertEquals(listOf(library), awaitUntil { it.items.isNotEmpty() }.items)
            viewModel.setQuery("20")
            val year = awaitUntil { state -> state.items.any { it.kind == CommandPalette.Kind.YEAR } }
                .items.first { it.kind == CommandPalette.Kind.YEAR }
            assertEquals("2 photos", year.subtitle)
            viewModel.choose(year)
            assertEquals((year.action as CommandPalette.Action.Search).filters, env.searchRequests.requests.value)
            // Nothing typed: the year chosen last, then the places of the app.
            val again = awaitUntil { it.items.size == 2 && it.query.isEmpty() }
            assertEquals(listOf(year.id, library.id), again.items.map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun wordsWithSeveralChipsAreASearchAndTheWordsAreTheLastEntry() = runTest {
        val viewModel = viewModel()
        viewModel.setFixed(listOf(library))
        viewModel.state.test {
            viewModel.setQuery("porto videos")
            val typed = awaitUntil { it.query == "porto videos" && it.items.isNotEmpty() }
            assertEquals(
                CommandPalette.Action.Search(listOf(SearchFilter.Videos, SearchFilter.Text("porto"))),
                typed.items.first().action,
            )
            assertEquals(
                CommandPalette.Action.Search(listOf(SearchFilter.Text("porto videos"))),
                typed.items.last().action,
            )
            cancelAndIgnoreRemainingEvents()
        }
    }
}
