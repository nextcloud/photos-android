/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.nextcloud.photos.core.data.library.SyncReason
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.model.SmartCondition
import com.nextcloud.photos.core.model.SmartRule
import com.nextcloud.photos.core.testing.remotePhoto
import com.nextcloud.photos.feature.library.LibraryTestEnvironment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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

/** Search with chips (SR-1, SR-2), its no-results state and offline banner (SPEC §6.3). */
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
        viewModelFactory {
            initializer {
                SearchViewModel(
                    env.accounts,
                    env.repository,
                    env.network,
                    env.people,
                    env.albums,
                    env.smartAlbums,
                    env.recentSearches,
                    env.searchRequests,
                    SavedStateHandle(),
                    ApplicationProvider.getApplicationContext(),
                )
            }
        },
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
    fun typedWordsSuggestChipsAndReturnAddsTheTopOne() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            viewModel.setQuery("lisb")
            val typing = awaitUntil { it.suggestions.isNotEmpty() }
            assertEquals(SearchFilter.Text("lisb"), typing.suggestions.last())
            viewModel.commit()
            val found = awaitUntil { it.searched && it.query.isEmpty() }
            assertEquals(listOf(SearchFilter.Text("lisb")), found.filters)
            assertEquals(1, found.count)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun theWordsOfALinkAreSearchedAsIfTyped() = runTest {
        env.searchRequests.requestText("porto")
        val viewModel = viewModel()
        viewModel.state.test {
            val found = awaitUntil { it.searched }
            assertEquals(1, found.count)
            assertTrue(found.query.isEmpty())
            assertEquals(null, env.searchRequests.texts.value)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun chipsNarrowAndRemovingOneWidensAgain() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            viewModel.add(SearchFilter.Photos)
            assertEquals(2, awaitUntil { it.searched }.count)
            viewModel.add(SearchFilter.Text("porto"))
            assertEquals(1, awaitUntil { it.searched && it.filters.size == 2 }.count)
            viewModel.add(SearchFilter.Videos)
            assertTrue(awaitUntil { it.searched && SearchFilter.Videos in it.filters }.noResults)
            viewModel.remove(SearchFilter.Text("porto"))
            viewModel.replace(SearchFilter.Videos, SearchFilter.Photos)
            val wide = awaitUntil { it.searched && it.filters == listOf(SearchFilter.Photos) }
            assertEquals(2, wide.count)
            assertEquals(listOf(SearchFilter.Photos), SearchFilter.decode(viewModel.encoded()))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aSentenceIsReadAsSeveralChipsAndReturnAddsThemAll() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            viewModel.setQuery("porto photos only")
            val typing = awaitUntil { it.understood.isNotEmpty() }
            assertEquals(listOf(SearchFilter.Photos, SearchFilter.Text("porto")), typing.understood)
            viewModel.commit()
            val found = awaitUntil { it.searched && it.query.isEmpty() }
            assertEquals(listOf(SearchFilter.Photos, SearchFilter.Text("porto")), found.filters)
            assertEquals(1, found.count)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun searchesAreRememberedAndCanBeForgotten() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            viewModel.add(SearchFilter.Text("porto"))
            viewModel.add(SearchFilter.Videos)
            val porto = listOf(SearchFilter.Text("porto"))
            val portoVideos = listOf(SearchFilter.Text("porto"), SearchFilter.Videos)
            assertEquals(listOf(portoVideos, porto), awaitUntil { it.recents.size == 2 }.recents)

            viewModel.clear()
            viewModel.search(porto)
            // The search moves to the top of the recent searches.
            awaitUntil { it.searched && it.filters == porto && it.recents.firstOrNull() == porto }

            viewModel.forget(porto)
            assertEquals(listOf(portoVideos), awaitUntil { it.recents.size == 1 }.recents)
            viewModel.clearRecents()
            awaitUntil { it.recents.isEmpty() }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aWordsChipCanBeChanged() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            viewModel.add(SearchFilter.Text("lisbon"))
            viewModel.changeWords(SearchFilter.Text("lisbon"), " porto ")
            assertEquals(1, awaitUntil { it.searched && it.filters == listOf(SearchFilter.Text("porto")) }.count)
            viewModel.changeWords(SearchFilter.Text("porto"), " ")
            awaitUntil { it.filters.isEmpty() }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun chipsAreSavedAsASmartAlbum() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            viewModel.add(SearchFilter.Text("porto"))
            awaitUntil { it.searched }
            viewModel.saveSmartAlbum("  Porto  ")
            assertEquals("Porto", awaitUntil { it.savedAs != null }.savedAs)
            val album = env.smartAlbums.albums(account.id).first().single()
            assertEquals("Porto", album.name)
            assertEquals(SmartRule.All(listOf(SmartRule.Condition(SmartCondition.Text("porto")))), album.rule)
            viewModel.dismissSaved()
            assertEquals(null, awaitUntil { it.savedAs == null }.savedAs)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun unknownWordEndsInNoResults() = runTest {
        val viewModel = viewModel()
        viewModel.state.test {
            viewModel.add(SearchFilter.Text("lisbon"))
            val found = awaitUntil { it.searched && it.filters == listOf(SearchFilter.Text("lisbon")) }
            assertFalse(found.noResults)
            assertEquals(1, found.results.count { it is com.nextcloud.photos.core.domain.timeline.GridItem.Photo })

            viewModel.replace(SearchFilter.Text("lisbon"), SearchFilter.Text("madrid"))
            assertTrue(awaitUntil { it.searched && it.filters == listOf(SearchFilter.Text("madrid")) }.noResults)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun offlineKeepsSearchingTheIndexOnTheDevice() = runTest {
        env.network.online.value = false
        val viewModel = viewModel()
        viewModel.state.test {
            viewModel.add(SearchFilter.Text("porto"))
            val state = awaitUntil { it.searched }
            assertFalse(state.online)
            assertFalse(state.noResults)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
