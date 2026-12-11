/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.People
import com.nextcloud.photos.feature.discover.R
import com.nextcloud.photos.feature.discover.people.PeopleRoute
import com.nextcloud.photos.feature.discover.people.PersonCovers
import com.nextcloud.photos.feature.discover.people.PersonDialog
import com.nextcloud.photos.feature.discover.people.PersonDialogs
import com.nextcloud.photos.feature.discover.people.PersonMenu
import com.nextcloud.photos.feature.discover.people.PersonViewModel
import com.nextcloud.photos.feature.discover.people.personErrorText
import com.nextcloud.photos.feature.discover.people.personTitle
import com.nextcloud.photos.feature.library.FolderSlots
import com.nextcloud.photos.feature.library.LibraryRoute
import com.nextcloud.photos.feature.library.PersonSelection
import com.nextcloud.photos.feature.library.grid.TileImageLoader

/**
 * The People view (PE-2), or a person's photos in the library's grid with the person's menu (PE-3), or the unassigned
 * faces with "Assign to person…" (PE-4).
 */
@Composable
internal fun PersonCollection(
    open: OpenCollection,
    images: TileImageLoader,
    covers: PersonCovers,
    onOpen: (OpenCollection) -> Unit,
    onOpenPhoto: (fileId: Long, personId: Long) -> Unit,
    onBack: () -> Unit,
    onLogIn: () -> Unit,
    actions: TagGridActions,
) {
    if (open is OpenCollection.Person) {
        PersonGrid(open.id, images, covers, onOpenPhoto, onBack, onLogIn, actions)
    } else {
        PeopleRoute(
            covers = covers,
            onOpen = { onOpen(OpenCollection.Person(it.id)) },
            onBack = onBack,
            onLogIn = onLogIn,
            onOpenUnassigned = { onOpen(OpenCollection.Person(People.UNASSIGNED_ID)) },
        )
    }
}

@Composable
private fun PersonGrid(
    personId: Long,
    images: TileImageLoader,
    covers: PersonCovers,
    onOpenPhoto: (fileId: Long, personId: Long) -> Unit,
    onBack: () -> Unit,
    onLogIn: () -> Unit,
    actions: TagGridActions,
    viewModel: PersonViewModel = hiltViewModel(key = "person-$personId"),
) {
    LaunchedEffect(personId) { viewModel.setPerson(personId) }
    // The faces Recognize put with nobody (PE-4) show in the same grid.
    val unassigned = personId == People.UNASSIGNED_ID
    val state by viewModel.state.collectAsStateWithLifecycle()
    val messages = remember { SnackbarHostState() }
    // Removed or merged into another person: back to the people.
    LaunchedEffect(state.gone) { if (state.gone) onBack() }
    val error = state.error?.takeUnless { it.isNameProblem }
    val errorText = error?.let { personErrorText(it) }
    val changed = state.changed
    val changedText = changed?.takeIf { state.dialog == null && error == null }?.let {
        pluralStringResource(if (it.moved) R.plurals.people_moved else R.plurals.people_removed, it.count, it.count)
    }
    LaunchedEffect(errorText, changedText) {
        val text = errorText ?: changedText ?: return@LaunchedEffect
        messages.showSnackbar(text)
        viewModel.messageShown()
    }
    Box(Modifier.fillMaxSize()) {
        LibraryRoute(
            images = images,
            onOpenPhoto = { onOpenPhoto(it, personId) },
            onBack = onBack,
            onLogIn = onLogIn,
            onAddToAlbum = actions.onAddToAlbum,
            onShareViaNextcloud = actions.onShareViaNextcloud,
            onShareLink = actions.onShareLink,
            onEditTags = actions.onEditTags,
            person = personId,
            personSelection = PersonSelection(
                onNotThisPerson = viewModel::notThisPerson,
                onMoveToPerson = { viewModel.open(PersonDialog.Move(it)) },
                unassigned = unassigned,
            ),
            folderSlots = FolderSlots(
                title = if (unassigned) stringResource(R.string.people_unassigned) else personTitle(state.person),
                actions = { PersonMenu(state, viewModel) },
                empty = {
                    StateMessage(
                        icon = Icons.Outlined.Person,
                        title = stringResource(if (unassigned) UNASSIGNED_EMPTY.first else PERSON_EMPTY.first),
                        message = stringResource(if (unassigned) UNASSIGNED_EMPTY.second else PERSON_EMPTY.second),
                    )
                },
            ),
        )
        SnackbarHost(messages, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp))
    }
    PersonDialogs(state, viewModel, covers)
}

private val PERSON_EMPTY = R.string.people_empty_person_title to R.string.people_empty_person_message
private val UNASSIGNED_EMPTY = R.string.people_unassigned_empty_title to R.string.people_unassigned_empty_message
