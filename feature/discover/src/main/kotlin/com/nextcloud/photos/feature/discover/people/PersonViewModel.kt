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
import com.nextcloud.photos.core.data.people.PeopleRepository
import com.nextcloud.photos.core.data.people.PersonNameException
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.NameProblem
import com.nextcloud.photos.core.model.People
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Why a change to a person did not happen (PE-3). */
enum class PersonActionError {
    NAME_EMPTY,
    NAME_DIGITS,
    NAME_SLASH,
    NAME_TAKEN,

    /** No connection: changes to people need the server. */
    OFFLINE,

    /** The server gives no Recognize API key that works (PE-1). */
    NO_ACCESS,
    FAILED,
    ;

    val isNameProblem: Boolean get() = this in setOf(NAME_EMPTY, NAME_DIGITS, NAME_SLASH, NAME_TAKEN)
}

/** Runs a change on the server and says what went wrong, if anything. */
internal object PersonActions {
    suspend fun run(tag: String, block: suspend () -> Unit): PersonActionError? = try {
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: PersonNameException) {
        when (e.problem) {
            NameProblem.EMPTY -> PersonActionError.NAME_EMPTY
            NameProblem.DIGITS -> PersonActionError.NAME_DIGITS
            NameProblem.SLASH -> PersonActionError.NAME_SLASH
            NameProblem.TAKEN -> PersonActionError.NAME_TAKEN
        }
    } catch (e: NetworkException) {
        PhotosLog.d(tag, "Change to a person failed: ${e.failure} ${e.httpStatus}")
        when {
            e.isNoAccess -> PersonActionError.NO_ACCESS
            e.failure == NetworkFailure.UNREACHABLE -> PersonActionError.OFFLINE
            else -> PersonActionError.FAILED
        }
    }
}

/** What a person's grid shows besides its photos (PE-3): the person, the sheet or dialog open, and the outcome. */
data class PersonUiState(
    val person: Person? = null,
    /** The grid shows the unassigned faces (PE-4), not a person: no menu, "Assign to person…" instead of "Move". */
    val unassigned: Boolean = false,
    /** Everyone else, to merge with or move photos to. */
    val others: List<Person> = emptyList(),
    val dialog: PersonDialog? = null,
    /** A change runs on the server. */
    val working: Boolean = false,
    val error: PersonActionError? = null,
    /** The person was removed or merged into another: the grid closes. */
    val gone: Boolean = false,
    /** Photos just taken from the person or moved to another one, for the message. */
    val changed: PersonChange? = null,
)

/** How many photos "Not this person" took from the person, or [moved] to another one. */
data class PersonChange(val count: Int, val moved: Boolean)

/** The dialogs and sheets of a person's grid. */
sealed interface PersonDialog {
    data object Rename : PersonDialog

    data object Merge : PersonDialog

    data object Remove : PersonDialog

    /** "Move to another person…" for the photos [fileIds]. */
    data class Move(val fileIds: List<Long>) : PersonDialog
}

/**
 * The menu and selection actions of a person's grid (PE-3, as iOS `PersonScreen`): rename, merge with another
 * person, hide on this device, remove the person, "Not this person" and "Move to another person…"; for the unassigned
 * faces ([People.UNASSIGNED_ID], PE-4, as iOS `UnassignedFacesScreen`) "Assign to person…".
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PersonViewModel @Inject constructor(accounts: AccountRepository, private val repository: PeopleRepository) :
    ViewModel() {
    private val account = accounts.currentAccount
    private val personId = MutableStateFlow<Long?>(null)
    private val local = MutableStateFlow(Local())

    private val people = account.flatMapLatest { account ->
        if (account == null) flowOf(emptyList()) else repository.people(account.id)
    }

    val state: StateFlow<PersonUiState> = combine(personId, people, local) { id, people, local ->
        PersonUiState(
            person = people.firstOrNull { it.id == id },
            unassigned = id == People.UNASSIGNED_ID,
            others = people.filter { it.id != id },
            dialog = local.dialog,
            working = local.working,
            error = local.error,
            gone = local.gone,
            changed = local.changed,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), PersonUiState())

    fun setPerson(id: Long) {
        personId.value = id
    }

    fun open(dialog: PersonDialog?) {
        local.value = local.value.copy(dialog = dialog)
    }

    fun rename(name: String) = change(keepDialogOnNameProblem = true) { account, id ->
        repository.rename(account, id, name)
    }

    fun merge(into: Person) = change(gone = true) { account, id -> repository.merge(account, id, into.id) }

    fun remove() = change(gone = true) { account, id -> repository.delete(account, id) }

    /** "Not this person" for [fileIds]. */
    fun notThisPerson(fileIds: List<Long>) = change { account, id ->
        local.value = local.value.copy(
            changed = PersonChange(repository.removeFromPerson(account, id, fileIds), moved = false),
        )
    }

    /** Moves the photos of the open "Move" sheet to [to], or to a new person named [newName]. */
    fun move(to: Person?, newName: String? = null) {
        val fileIds = (local.value.dialog as? PersonDialog.Move)?.fileIds ?: return
        change(keepDialogOnNameProblem = true) { account, id ->
            val count = repository.moveToPerson(account, id, fileIds, to?.id, newName)
            local.value = local.value.copy(changed = PersonChange(count, moved = true))
        }
    }

    fun setHidden(hidden: Boolean) {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            val id = personId.value ?: return@launch
            repository.setHidden(current.id, id, hidden)
        }
    }

    fun messageShown() {
        local.value = local.value.copy(error = null, changed = null)
    }

    private fun change(
        gone: Boolean = false,
        keepDialogOnNameProblem: Boolean = false,
        block: suspend (com.nextcloud.photos.core.model.Account, Long) -> Unit,
    ) {
        viewModelScope.launch {
            val current = account.first() ?: return@launch
            val id = personId.value ?: return@launch
            local.value = local.value.copy(working = true, error = null)
            val error = PersonActions.run(TAG) { block(current, id) }
            val dialog = local.value.dialog.takeIf { keepDialogOnNameProblem && error?.isNameProblem == true }
            local.value = local.value.copy(
                working = false,
                error = error,
                dialog = dialog,
                gone = gone && error == null,
            )
        }
    }

    private data class Local(
        val dialog: PersonDialog? = null,
        val working: Boolean = false,
        val error: PersonActionError? = null,
        val gone: Boolean = false,
        val changed: PersonChange? = null,
    )

    private companion object {
        const val TAG = "Person"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
