/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.widgets.config

import android.appwidget.AppWidgetManager
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.people.PeopleRepository
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.Album
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.model.WidgetConfig
import com.nextcloud.photos.core.model.WidgetInterval
import com.nextcloud.photos.core.model.WidgetSource
import com.nextcloud.photos.widgets.WidgetConfigStore
import com.nextcloud.photos.widgets.WidgetKind
import com.nextcloud.photos.widgets.WidgetScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the widget configuration shows (SPEC §7.22). */
data class WidgetConfigUiState(
    val kind: WidgetKind? = null,
    val config: WidgetConfig = WidgetConfig(),
    /** All accounts; the choice is offered when there is more than one. */
    val accounts: List<Account> = emptyList(),
    /** The account the widget shows: the chosen one, else the one shown in the app. */
    val account: Account? = null,
    /** Own and shared albums of [account], for an album as source. */
    val albums: List<Album> = emptyList(),
    /** Named people of [account] (PE-3) that are not hidden, for a person as source. */
    val people: List<Person> = emptyList(),
    val loaded: Boolean = false,
)

/**
 * The configuration of a widget (SPEC §7.22): its account when there are several, where its photos come from (photo
 * frame: favourites, memories, an album or the library; album widget: favourites or an album), and for the frame how
 * often the photo changes and whether the order is shuffled.
 */
@HiltViewModel
class WidgetConfigViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val accounts: AccountRepository,
    private val albums: AlbumRepository,
    private val people: PeopleRepository,
    private val configs: WidgetConfigStore,
    private val scheduler: WidgetScheduler,
) : ViewModel() {
    val widgetId: Int = savedState[AppWidgetManager.EXTRA_APPWIDGET_ID] ?: AppWidgetManager.INVALID_APPWIDGET_ID

    private val kind: WidgetKind? = scheduler.kindOf(widgetId)

    private val config = MutableStateFlow<WidgetConfig?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<WidgetConfigUiState> = combine(
        config,
        accounts.accounts,
        accounts.currentAccount,
    ) { config, all, current -> Triple(config, all, current) }
        .flatMapLatest { (config, all, current) ->
            val account = config?.account?.let { id -> all.find { it.id.value == id } } ?: current
            val albumList = if (account == null) flowOf(emptyList()) else albums.albums(account.id)
            val peopleList = if (account == null) flowOf(emptyList()) else people.people(account.id)
            combine(albumList, peopleList) { list, persons ->
                WidgetConfigUiState(
                    kind = kind,
                    config = config ?: WidgetConfig(),
                    accounts = all,
                    account = account,
                    albums = list.sortedBy { it.name.lowercase() },
                    people = persons.filter { !it.unnamed && !it.hidden }.sortedBy { it.name.lowercase() },
                    loaded = config != null,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), WidgetConfigUiState())

    init {
        viewModelScope.launch { config.value = configs.get(widgetId) ?: WidgetConfig() }
    }

    fun selectAccount(account: AccountId) = config.update { current ->
        val base = current ?: WidgetConfig()
        // An album or a person belongs to one account.
        val source = if (base.source.ofAccount) WidgetSource.Favorites else base.source
        base.copy(account = account.value, source = source)
    }

    fun selectSource(source: WidgetSource) = config.update { (it ?: WidgetConfig()).copy(source = source) }

    fun selectInterval(interval: WidgetInterval) = config.update { (it ?: WidgetConfig()).copy(interval = interval) }

    fun setShuffle(shuffle: Boolean) = config.update { (it ?: WidgetConfig()).copy(shuffle = shuffle) }

    /** Saves the settings and draws the widget with them; [onSaved] then closes the configuration. */
    fun save(onSaved: () -> Unit) {
        viewModelScope.launch {
            val chosen = config.value ?: WidgetConfig()
            // An album's widget names its account, so that it keeps the album when the app shows another one.
            val account = chosen.account
                ?: state.value.account?.id?.value?.takeIf { chosen.source.ofAccount }
            configs.set(widgetId, chosen.copy(account = account))
            scheduler.reschedule()
            scheduler.update(widgetId)
            onSaved()
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
