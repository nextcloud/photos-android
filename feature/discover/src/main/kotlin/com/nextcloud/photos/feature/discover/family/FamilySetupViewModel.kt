/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.family

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.family.FamilyLibrary
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.FamilyLibrarySettings
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.model.SharedFolder
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import dagger.hilt.android.lifecycle.HiltViewModel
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

/** The folders the family library can use: null while they are looked for; [failure] when they could not be. */
data class FamilyFolders(val folders: List<SharedFolder>? = null, val failure: NetworkFailure? = null)

data class FamilySetupUiState(
    val settings: FamilyLibrarySettings = FamilyLibrarySettings(),
    val folders: FamilyFolders = FamilyFolders(),
    /** Named people of Recognize, most photos first. */
    val people: List<Person> = emptyList(),
    val dismissed: Int = 0,
    /** Whether the family folder is one of the timeline folders (or below one). */
    val inLibrary: Boolean = true,
)

/** What the family library's options do. */
data class FamilySetupActions(
    val onChoose: (SharedFolder) -> Unit = {},
    val onMember: (String, Boolean) -> Unit = { _, _ -> },
    val onCopies: (Boolean) -> Unit = {},
    val onShowInLibrary: () -> Unit = {},
    val onShowDismissedAgain: () -> Unit = {},
    val onTurnOff: () -> Unit = {},
    val onRetry: () -> Unit = {},
)

/** Settings › Family library (SPEC §8, as iOS `FamilyLibrarySetupScreen`). */
@HiltViewModel
@Suppress("TooManyFunctions") // one action per control of the page
class FamilySetupViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val family: FamilyLibrary,
) : ViewModel() {
    private val folders = MutableStateFlow(FamilyFolders())

    val state: StateFlow<FamilySetupUiState> = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) {
            flowOf(FamilySetupUiState())
        } else {
            val settings = family.settings(account.id)
            val inLibrary = settings.flatMapLatest { current ->
                current.folder?.let { family.inLibrary(account.id, it.path) } ?: flowOf(true)
            }
            combine(
                settings,
                folders,
                family.namedPeople(account.id),
                family.dismissedCount(account.id),
                inLibrary,
            ) { current, folders, people, dismissed, shown ->
                FamilySetupUiState(current, folders, people, dismissed, shown)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), FamilySetupUiState())

    init {
        loadFolders()
    }

    /** Looks for the folders the family library can use. */
    fun loadFolders() {
        folders.value = FamilyFolders()
        withAccount { account ->
            folders.value = try {
                FamilyFolders(family.sharedFolders(account))
            } catch (e: NetworkException) {
                FamilyFolders(emptyList(), failure = e.failure)
            }
        }
    }

    fun choose(folder: SharedFolder) = withAccount { account -> family.update(account) { it.copy(folder = folder) } }

    fun setMember(name: String, member: Boolean) = withAccount { account ->
        family.update(account) { settings ->
            val others = settings.members - name
            settings.copy(members = if (member) others + name else others)
        }
    }

    fun setCopies(copies: Boolean) = withAccount { account -> family.update(account) { it.copy(copies = copies) } }

    fun showInLibrary() = withAccount { account ->
        val folder = family.settings(account.id).first().folder ?: return@withAccount
        runCatching { family.showInLibrary(account, folder.path) }
    }

    fun showDismissedAgain() = withAccount { family.showDismissedAgain(it) }

    fun turnOff() = withAccount { family.turnOff(it) }

    private fun withAccount(block: suspend (Account) -> Unit) {
        viewModelScope.launch { accounts.currentAccount.first()?.let { block(it) } }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
