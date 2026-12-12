/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.people

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.films.ThroughTheYearsRepository
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.ui.LocalThroughTheYearsLauncher
import com.nextcloud.photos.feature.discover.R
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** The "Through the years" row of Memories: whether the server has Recognize, and the people offered. */
data class ThroughTheYearsRowState(
    val loaded: Boolean = false,
    val recognize: Boolean = false,
    val people: List<Person> = emptyList(),
)

/** The named people with enough photos to change over time (as iOS `ThroughTheYearsRow`). */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ThroughTheYearsRowViewModel @Inject constructor(
    accounts: AccountRepository,
    features: ServerFeaturesRepository,
    repository: ThroughTheYearsRepository,
) : ViewModel() {
    val state: StateFlow<ThroughTheYearsRowState> = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) {
            flowOf(ThroughTheYearsRowState(loaded = true))
        } else {
            combine(
                features.observe(account.id).map { it?.recognize == true },
                repository.candidates(account.id),
            ) { recognize, people -> ThroughTheYearsRowState(loaded = true, recognize = recognize, people = people) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ThroughTheYearsRowState())

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

@Composable
internal fun ThroughTheYearsRowRoute(
    covers: PersonCovers,
    modifier: Modifier = Modifier,
    viewModel: ThroughTheYearsRowViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val launcher = LocalThroughTheYearsLauncher.current ?: return
    ThroughTheYearsRow(state, covers, launcher::open, modifier)
}

/**
 * "Through the years" in Memories (SPEC §8, as iOS §16.6, between Then and now and the birthdays): the named people,
 * each a film; without Recognize or without named people, a line that says what is needed.
 */
@Composable
fun ThroughTheYearsRow(
    state: ThroughTheYearsRowState,
    covers: PersonCovers,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.loaded) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.people_through_the_years),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        when {
            !state.recognize -> Note(stringResource(R.string.years_row_needs_recognize))

            state.people.isEmpty() -> Note(stringResource(R.string.years_row_needs_names))

            else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(state.people, key = { it.id }) { person ->
                    val label = stringResource(R.string.years_row_person, person.name)
                    Column(
                        Modifier
                            .width(PERSON_WIDTH.dp)
                            .clickable(role = Role.Button) { onOpen(person.name) }
                            .clearAndSetSemantics {
                                contentDescription = label
                                role = Role.Button
                                onClick {
                                    onOpen(person.name)
                                    true
                                }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FaceCover(person.cover, covers, Modifier.size(FACE.dp))
                        Text(
                            person.name,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Outlined.Face, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 4.dp),
        )
    }
}

private const val FACE = 84
private const val PERSON_WIDTH = 90
