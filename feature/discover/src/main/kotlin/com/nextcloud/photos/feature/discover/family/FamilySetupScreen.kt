/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.family

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.model.FamilyLibrarySettings
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.model.SharedFolder
import com.nextcloud.photos.core.ui.FailureBanner
import com.nextcloud.photos.feature.discover.R
import com.nextcloud.photos.feature.discover.people.FaceCover
import com.nextcloud.photos.feature.discover.people.PersonCovers

private val AVATAR = 40.dp

/** Settings › Family library with its view model (SPEC §8, as iOS §16.7.2). */
@Composable
fun FamilySetupRoute(
    covers: PersonCovers,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FamilySetupViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    FamilySetupScreen(
        state = state,
        covers = covers,
        onBack = onBack,
        actions = FamilySetupActions(
            onChoose = viewModel::choose,
            onMember = viewModel::setMember,
            onCopies = viewModel::setCopies,
            onShowInLibrary = viewModel::showInLibrary,
            onShowDismissedAgain = viewModel::showDismissedAgain,
            onTurnOff = viewModel::turnOff,
            onRetry = viewModel::loadFolders,
        ),
        modifier = modifier,
    )
}

/**
 * The family library's options (as iOS `FamilyLibrarySetupScreen`): the shared family folder, the family members (named
 * people of Recognize), move or copy, and while it is set up "Suggest dismissed photos again" and "Turn off".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FamilySetupScreen(
    state: FamilySetupUiState,
    covers: PersonCovers,
    onBack: () -> Unit,
    actions: FamilySetupActions,
    modifier: Modifier = Modifier,
) {
    var confirmOff by rememberSaveable { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.family_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.family_back))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.padding(padding)) {
            folderSection(state, actions)
            memberSection(state, covers, actions)
            copySection(state.settings.copies, actions)
            if (state.settings.isSetUp) offSection(state, actions) { confirmOff = true }
        }
    }
    if (confirmOff) {
        AlertDialog(
            onDismissRequest = { confirmOff = false },
            title = { Text(stringResource(R.string.family_turn_off_question)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmOff = false
                    actions.onTurnOff()
                }) { Text(stringResource(R.string.family_turn_off_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmOff = false }) { Text(stringResource(R.string.family_cancel)) }
            },
        )
    }
}

private fun LazyListScope.header(title: Int) {
    item(key = "header-$title") {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
        )
    }
}

private fun LazyListScope.footer(key: String, content: @Composable () -> Unit) {
    item(key = key) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { content() }
    }
}

@Composable
private fun FooterText(text: String, color: Color? = null) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = color ?: MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun LazyListScope.folderSection(state: FamilySetupUiState, actions: FamilySetupActions) {
    header(R.string.family_folder_header)
    val folders = state.folders.folders
    val failure = state.folders.failure
    when {
        folders == null -> item(key = "folders-loading") {
            ListItem(
                headlineContent = { Text(stringResource(R.string.family_folders_loading)) },
                leadingContent = { CircularProgressIndicator(Modifier.size(24.dp)) },
            )
        }

        failure != null -> item(key = "folders-failed") { FailureBanner(failure, onRetry = actions.onRetry) }

        folders.isEmpty() -> footer("folders-empty") { FooterText(stringResource(R.string.family_folders_empty)) }

        else -> Unit
    }
    items(folders.orEmpty(), key = { "folder-${it.path}" }) { folder ->
        val chosen = state.settings.folder?.path == folder.path
        ListItem(
            headlineContent = { Text(folder.name) },
            supportingContent = { Text(folderDetail(folder)) },
            leadingContent = {
                Icon(
                    if (folder.kind ==
                        SharedFolder.Kind.GROUP_FOLDER
                    ) {
                        Icons.Outlined.Groups
                    } else {
                        Icons.Outlined.FolderShared
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            trailingContent = {
                if (chosen) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            },
            modifier = Modifier.selectable(chosen, role = Role.RadioButton) { actions.onChoose(folder) },
        )
    }
    val folder = state.settings.folder
    footer("folder-footer") {
        if (folder != null && !state.inLibrary) {
            Column {
                FooterText(stringResource(R.string.family_not_in_library))
                TextButton(onClick = actions.onShowInLibrary) { Text(stringResource(R.string.family_show_in_library)) }
            }
        } else {
            FooterText(stringResource(R.string.family_folder_footer))
        }
    }
}

@Composable
internal fun folderDetail(folder: SharedFolder): String = when (folder.kind) {
    SharedFolder.Kind.RECEIVED -> if (folder.ownerDisplayName.isEmpty()) {
        stringResource(R.string.family_folder_shared_with_you)
    } else {
        stringResource(R.string.family_folder_shared_by, folder.ownerDisplayName)
    }

    SharedFolder.Kind.GROUP_FOLDER -> stringResource(R.string.family_folder_team)

    SharedFolder.Kind.OWN -> if (folder.sharedWith.isEmpty()) {
        stringResource(R.string.family_folder_shared_by_you)
    } else {
        stringResource(R.string.family_folder_shared_with, listText(folder.sharedWith))
    }
}

/** "Ben", "Ben and Family", "Ben, Anna and Family". */
@Composable
internal fun listText(names: List<String>): String = when (names.size) {
    0 -> ""
    1 -> names.single()
    else -> stringResource(R.string.family_list_and, names.dropLast(1).joinToString(", "), names.last())
}

private fun LazyListScope.memberSection(state: FamilySetupUiState, covers: PersonCovers, actions: FamilySetupActions) {
    header(R.string.family_members_header)
    if (state.people.isEmpty()) {
        footer("members-empty") { FooterText(stringResource(R.string.family_members_empty)) }
    }
    items(state.people, key = { "person-${it.id}" }) { person: Person ->
        val member = person.name in state.settings.members
        ListItem(
            headlineContent = { Text(person.name) },
            leadingContent = { FaceCover(person.cover, covers, Modifier.size(AVATAR)) },
            trailingContent = { Switch(checked = member, onCheckedChange = null) },
            modifier = Modifier.toggleable(member, role = Role.Switch) { actions.onMember(person.name, it) },
        )
    }
}

private fun LazyListScope.copySection(copies: Boolean, actions: FamilySetupActions) {
    header(R.string.family_add_by)
    listOf(false to R.string.family_moving, true to R.string.family_copying).forEach { (value, label) ->
        item(key = "copies-$value") {
            ListItem(
                headlineContent = { Text(stringResource(label)) },
                leadingContent = { RadioButton(selected = copies == value, onClick = null) },
                modifier = Modifier.selectable(copies == value, role = Role.RadioButton) { actions.onCopies(value) },
            )
        }
    }
    footer("copies-footer") { FooterText(stringResource(R.string.family_add_by_footer)) }
}

private fun LazyListScope.offSection(state: FamilySetupUiState, actions: FamilySetupActions, onTurnOff: () -> Unit) {
    item(key = "off-spacer") { Spacer(Modifier.height(16.dp)) }
    if (state.dismissed > 0) {
        item(key = "dismissed-again") {
            TextButton(onClick = actions.onShowDismissedAgain, modifier = Modifier.padding(horizontal = 4.dp)) {
                Text(stringResource(R.string.family_suggest_dismissed_again))
            }
        }
    }
    item(key = "turn-off") {
        TextButton(onClick = onTurnOff, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text(stringResource(R.string.family_turn_off), color = MaterialTheme.colorScheme.error)
        }
    }
    footer("off-footer") { FooterText(stringResource(R.string.family_turn_off_footer)) }
}

@ThemePreviews
@Composable
private fun FamilySetupPreview() {
    PhotosTheme {
        FamilySetupScreen(
            state = FamilySetupUiState(
                settings = FamilyLibrarySettings(SharedFolder("/Family", SharedFolder.Kind.OWN), listOf("Anna")),
                folders = FamilyFolders(
                    listOf(
                        SharedFolder("/Family", SharedFolder.Kind.OWN, sharedWith = listOf("Ben", "Family")),
                        SharedFolder("/Grandpa's scans", SharedFolder.Kind.RECEIVED, "Grandpa"),
                    ),
                ),
                people = listOf(Person(1, "Anna", 120), Person(2, "Ben", 80)),
            ),
            covers = PersonCovers.None,
            onBack = {},
            actions = FamilySetupActions(),
        )
    }
}
