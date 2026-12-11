/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.people

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.model.PersonCover
import com.nextcloud.photos.core.ui.FailureBanner
import com.nextcloud.photos.core.ui.OfflineBanner
import com.nextcloud.photos.feature.discover.R

/**
 * The picture of a person's cover. [whole] asks for the whole photo (its own aspect ratio, drawn to fill the bounds
 * given), which [FaceCover] moves so that the face fills the circle; otherwise a square preview. The app provides it
 * (the image loader lives there).
 */
fun interface PersonCovers {
    @Composable
    fun Image(cover: PersonCover, whole: Boolean, modifier: Modifier)

    companion object {
        /** No pictures, for previews and tests: the circle's background shows. */
        val None = PersonCovers { _, _, _ -> }
    }
}

/** The People view (SPEC §7.9, PE-1, PE-2) with its view model; a person opens their photos ([onOpen]). */
@Composable
fun PeopleRoute(
    covers: PersonCovers,
    onOpen: (Person) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onLogIn: () -> Unit = {},
    selectedId: Long? = null,
    onOpenUnassigned: (() -> Unit)? = null,
    viewModel: PeopleViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    PeopleScreen(
        state = state,
        covers = covers,
        onOpen = onOpen,
        onBack = onBack,
        modifier = modifier,
        actions = PeopleActions(
            onRefresh = viewModel::refresh,
            onLogIn = onLogIn,
            onRename = viewModel::startRename,
            onHidden = viewModel::setHidden,
            onShowHidden = viewModel::setShowHidden,
            onOpenUnassigned = onOpenUnassigned,
        ),
        selectedId = selectedId,
    )
    state.renaming?.let { person ->
        PersonNameDialog(
            person = person,
            error = state.actionError?.takeIf { it.isNameProblem },
            onSave = { viewModel.rename(person, it) },
            onDismiss = {
                viewModel.startRename(null)
                viewModel.errorShown()
            },
        )
    }
}

/** What the People view can do besides opening a person. */
class PeopleActions(
    val onRefresh: () -> Unit = {},
    val onLogIn: () -> Unit = {},
    /** "Add name" / "Rename…" of a card's menu. */
    val onRename: (Person) -> Unit = {},
    /** "Hide person" / "Show person" (on this device). */
    val onHidden: (Person, Boolean) -> Unit = { _, _ -> },
    val onShowHidden: (Boolean) -> Unit = {},
    /** "Unassigned faces" in the top bar (PE-4, as iOS); null leaves it out. */
    val onOpenUnassigned: (() -> Unit)? = null,
)

/**
 * The people Recognize found as round face covers (PE-2, as the Photos web app and iOS): most photos first, unnamed
 * people as "Add name"; a long press offers Rename and Hide. People hidden on this device are left out, with a note
 * that says so and a way to show them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleScreen(
    state: PeopleUiState,
    covers: PersonCovers,
    onOpen: (Person) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: PeopleActions = PeopleActions(),
    selectedId: Long? = null,
) {
    val messages = remember { SnackbarHostState() }
    val error = state.actionError?.takeUnless { it.isNameProblem }
    val errorText = error?.let { personErrorText(it) }
    LaunchedEffect(error) { errorText?.let { messages.showSnackbar(it) } }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.people_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.people_back))
                    }
                },
                actions = {
                    // Recognize's faces of nobody, where the server lets the app see people at all.
                    actions.onOpenUnassigned?.takeUnless { state.noAccess }?.let { open ->
                        IconButton(onClick = open) {
                            Icon(Icons.Outlined.PersonSearch, stringResource(R.string.people_unassigned))
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(messages) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing && state.loaded,
            onRefresh = actions.onRefresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            PeopleContent(state, covers, onOpen, actions, selectedId)
        }
    }
}

@Composable
private fun PeopleContent(
    state: PeopleUiState,
    covers: PersonCovers,
    onOpen: (Person) -> Unit,
    actions: PeopleActions,
    selectedId: Long?,
) {
    val failure = state.failure
    when {
        !state.loaded -> Unit

        state.noAccess && state.people.isEmpty() -> StateMessage(
            icon = Icons.Outlined.PersonOff,
            title = stringResource(R.string.people_unavailable_title),
            message = stringResource(R.string.people_no_access),
        )

        // Nothing known yet: skeleton circles while the first listing runs.
        state.people.isEmpty() && state.refreshing -> PeopleSkeleton()

        state.people.isEmpty() -> NoPeople(state, actions)

        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(CARD_MIN),
            contentPadding = PaddingValues(start = GRID_PADDING, end = GRID_PADDING, top = 8.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            val full: (LazyGridItemSpanScope) -> GridItemSpan = { GridItemSpan(it.maxLineSpan) }
            when {
                !state.online -> item(span = full) { OfflineBanner() }

                state.noAccess -> item(span = full) { NoAccessNote() }

                failure != null -> item(span = full) {
                    FailureBanner(failure, onRetry = actions.onRefresh, onLogIn = actions.onLogIn)
                }
            }
            items(state.shown, key = { it.id }) { person ->
                PersonCard(person, covers, onOpen, actions, selected = person.id == selectedId)
            }
            if (state.hiddenCount > 0) {
                item(span = full) { HiddenNote(state, actions.onShowHidden) }
            }
        }
    }
}

/** Nobody yet: Recognize found no one (or it was not read yet), and why when offline or failed. */
@Composable
private fun NoPeople(state: PeopleUiState, actions: PeopleActions) {
    val failure = state.failure
    Column {
        if (!state.online) OfflineBanner()
        if (failure != null && state.online) {
            FailureBanner(failure, onRetry = actions.onRefresh, onLogIn = actions.onLogIn)
        }
        StateMessage(
            icon = Icons.Outlined.Person,
            title = stringResource(R.string.people_empty_title),
            message = stringResource(R.string.people_empty_message),
        )
    }
}

/** A person as a round face cover with the name ("Add name" while unnamed) and the number of photos (PE-2). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PersonCard(
    person: Person,
    covers: PersonCovers,
    onOpen: (Person) -> Unit,
    actions: PeopleActions,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    var menu by remember { mutableStateOf(false) }
    val count = pluralStringResource(R.plurals.people_photos, person.count, person.count)
    val name = personName(person)
    val description = stringResource(R.string.people_person_description, name, count)
    val renameLabel = stringResource(if (person.unnamed) R.string.people_add_name else R.string.people_rename)
    val hideLabel = stringResource(if (person.hidden) R.string.people_show_person else R.string.people_hide_person)
    val colors = MaterialTheme.colorScheme
    Box(modifier) {
        Column(
            Modifier
                .clip(MaterialTheme.shapes.medium)
                .combinedClickable(onClick = { onOpen(person) }, onLongClick = { menu = true })
                .clearAndSetSemantics {
                    contentDescription = description
                    role = Role.Button
                    this.selected = selected
                    customActions = listOf(
                        CustomAccessibilityAction(renameLabel) { actions.onRename(person).let { true } },
                        CustomAccessibilityAction(hideLabel) { actions.onHidden(person, !person.hidden).let { true } },
                    )
                }
                .alpha(if (person.hidden) HIDDEN_ALPHA else 1f)
                .padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            FaceCover(
                person.cover,
                covers,
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .then(if (selected) Modifier.border(RING, colors.primary, CircleShape) else Modifier),
            )
            Text(
                name,
                style = MaterialTheme.typography.titleSmall,
                color = if (person.unnamed) colors.primary else colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(count, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(renameLabel) }, onClick = {
                menu = false
                actions.onRename(person)
            })
            DropdownMenuItem(text = { Text(hideLabel) }, onClick = {
                menu = false
                actions.onHidden(person, !person.hidden)
            })
        }
    }
}

/** The name of a person as shown: "Add name" while Recognize has none. */
@Composable
fun personName(person: Person): String = if (person.unnamed) stringResource(R.string.people_add_name) else person.name

/** The title of a person's grid: "Unnamed person" while Recognize has no name (as iOS). */
@Composable
fun personTitle(person: Person?): String = when {
    person == null -> ""
    person.unnamed -> stringResource(R.string.people_unnamed)
    else -> person.name
}

/**
 * A person's face in a circle (PE-2): the cover photo moved and scaled so that the face, with some room around it,
 * fills the circle (as the Photos web app's `useFaceCover`); a square preview while the photo's size is not known;
 * a person glyph without cover.
 */
@Composable
fun FaceCover(cover: PersonCover?, covers: PersonCovers, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.clip(CircleShape).background(colors.surfaceContainerHigh)) {
        val crop = cover?.crop
        when {
            cover == null -> Icon(
                Icons.Outlined.Person,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center).size(GLYPH),
            )

            crop == null -> covers.Image(cover, whole = false, Modifier.fillMaxSize())

            else -> {
                val width = maxWidth / (crop.right - crop.left).toFloat()
                val height = maxHeight / (crop.bottom - crop.top).toFloat()
                covers.Image(
                    cover,
                    whole = true,
                    Modifier
                        .wrapContentSize(Alignment.TopStart, unbounded = true)
                        .offset(x = -width * crop.left.toFloat(), y = -height * crop.top.toFloat())
                        .requiredSize(width, height),
                )
            }
        }
    }
}

/** Under the grid: how many people are hidden on this device, and a way to show them (as iOS). */
@Composable
private fun HiddenNote(state: PeopleUiState, onShowHidden: (Boolean) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            pluralStringResource(R.plurals.people_hidden_note, state.hiddenCount, state.hiddenCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        TextButton(onClick = { onShowHidden(!state.showHidden) }) {
            Text(stringResource(if (state.showHidden) R.string.people_hide_hidden else R.string.people_show_hidden))
        }
    }
}

/** Above the people known on the device when the server stopped giving a key (PE-1). */
@Composable
private fun NoAccessNote() {
    Text(
        stringResource(R.string.people_no_access),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(8.dp),
    )
}

/** What went wrong with a change to a person, for a message. */
@Composable
fun personErrorText(error: PersonActionError): String = stringResource(
    when (error) {
        PersonActionError.NAME_EMPTY -> R.string.people_name_empty
        PersonActionError.NAME_DIGITS -> R.string.people_name_digits
        PersonActionError.NAME_SLASH -> R.string.people_name_slash
        PersonActionError.NAME_TAKEN -> R.string.people_name_taken
        PersonActionError.OFFLINE -> R.string.people_offline
        PersonActionError.NO_ACCESS -> R.string.people_no_access
        PersonActionError.FAILED -> R.string.people_failed
    },
)

/** Grey circles while the people load for the first time (SPEC §6.3: no spinners where content can be shown). */
@Composable
private fun PeopleSkeleton() {
    val colors = MaterialTheme.colorScheme
    LazyVerticalGrid(
        columns = GridCells.Adaptive(CARD_MIN),
        contentPadding = PaddingValues(start = GRID_PADDING, end = GRID_PADDING, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        userScrollEnabled = false,
        modifier = Modifier.fillMaxSize().clearAndSetSemantics {},
    ) {
        items(SKELETON_CARDS) {
            Column(
                Modifier.padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape).background(colors.surfaceContainerHigh))
                Box(Modifier.fillMaxWidth(HALF).height(LINE).clip(CircleShape).background(colors.surfaceContainerHigh))
            }
        }
    }
}

private val RING = 3.dp
private val GLYPH = 48.dp
private val LINE = 12.dp
private val CARD_MIN = 112.dp
private val GRID_PADDING = 12.dp
private const val HALF = 0.5f
private const val HIDDEN_ALPHA = 0.45f
private const val SKELETON_CARDS = 9
