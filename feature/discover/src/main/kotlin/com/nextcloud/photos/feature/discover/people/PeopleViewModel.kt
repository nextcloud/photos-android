/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.people

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.connectivity.NetworkMonitor
import com.nextcloud.photos.core.data.people.PeopleRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.people.isNoAccess
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The People screen (PE-1, PE-2). */
data class PeopleUiState(
    /** Everyone known here, hidden ones too, most faces first. */
    val people: List<Person> = emptyList(),
    /** Hidden people show too (dimmed), after "Show hidden people". */
    val showHidden: Boolean = false,
    /** False until the database answered (skeleton instead of the empty state). */
    val loaded: Boolean = false,
    val refreshing: Boolean = false,
    /** The last refresh failed; the people known on the device still show. */
    val failure: NetworkFailure? = null,
    /** The server gives no Recognize API key that works (PE-1). */
    val noAccess: Boolean = false,
    val online: Boolean = true,
    /** The person being named or renamed, while the name dialog shows. */
    val renaming: Person? = null,
    /** What the last change on the server ran into, until it was shown. */
    val actionError: PersonActionError? = null,
) {
    val hiddenCount: Int get() = people.count { it.hidden }

    /** The people the grid shows. */
    val shown: List<Person> get() = if (showHidden) people else people.filterNot { it.hidden }
}

/** The people of the Recognize app (PE-2), from the library database; read from the server when shown. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PeopleViewModel @Inject constructor(
    accounts: AccountRepository,
    private val repository: PeopleRepository,
    network: NetworkMonitor,
) : ViewModel() {
    private val account = accounts.currentAccount
    private val refresh = MutableStateFlow(Refresh())
    private val local = MutableStateFlow(Local())

    private val people = account.flatMapLatest { account ->
        if (account == null) flowOf(null) else repository.people(account.id)
    }

    val state: StateFlow<PeopleUiState> =
        combine(people, refresh, local, network.online) { people, refresh, local, online ->
            PeopleUiState(
                people = people.orEmpty(),
                showHidden = local.showHidden,
                loaded = people != null,
                refreshing = refresh.running,
                failure = refresh.failure,
                noAccess = refresh.noAccess,
                online = online,
                renaming = local.renaming,
                actionError = local.error,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), PeopleUiState())

    init {
        // Read when shown and for each account.
        viewModelScope.launch { account.filterNotNull().distinctUntilChangedBy { it.id }.collect { refresh() } }
    }

    /** Reads the people from the server again (pull to refresh). */
    fun refresh() {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            refresh.value = refresh.value.copy(running = true)
            refresh.value = try {
                repository.refreshList(current)
                Refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetworkException) {
                PhotosLog.d(TAG, "People not read: ${e.failure}")
                if (e.isNoAccess) Refresh(noAccess = true) else Refresh(failure = e.failure)
            }
        }
    }

    fun setShowHidden(show: Boolean) {
        local.value = local.value.copy(showHidden = show)
    }

    fun setHidden(person: Person, hidden: Boolean) {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            repository.setHidden(current.id, person.id, hidden)
        }
    }

    /** Opens the name dialog for [person]; null closes it. */
    fun startRename(person: Person?) {
        local.value = local.value.copy(renaming = person)
    }

    fun rename(person: Person, name: String) {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            val error = PersonActions.run(TAG) { repository.rename(current, person.id, name) }
            local.value = local.value.copy(renaming = if (error?.isNameProblem == true) person else null, error = error)
        }
    }

    fun errorShown() {
        local.value = local.value.copy(error = null)
    }

    private data class Refresh(
        val running: Boolean = false,
        val failure: NetworkFailure? = null,
        val noAccess: Boolean = false,
    )

    private data class Local(
        val showHidden: Boolean = false,
        val renaming: Person? = null,
        val error: PersonActionError? = null,
    )

    private companion object {
        const val TAG = "People"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
