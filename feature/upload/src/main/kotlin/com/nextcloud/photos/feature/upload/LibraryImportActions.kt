/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.data.upload.LibraryImportProgress
import com.nextcloud.photos.core.domain.libraryimport.ImportOptions
import com.nextcloud.photos.core.domain.libraryimport.ImportPlan
import com.nextcloud.photos.core.domain.libraryimport.ImportSkipReason
import com.nextcloud.photos.core.domain.libraryimport.ImportSourceKind

/** What the import sheet does. */
data class LibraryImportActions(
    val onChooseFiles: () -> Unit = {},
    val onChooseFolder: () -> Unit = {},
    val onOptions: (ImportOptions) -> Unit = {},
    val onImport: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onRestart: () -> Unit = {},
    val onClose: () -> Unit = {},
)

/** The import sheet of [viewModel] while it is open, with the system's pickers for ZIP parts and folders. */
@Composable
fun LibraryImportHost(viewModel: LibraryImportViewModel) {
    val current by viewModel.state.collectAsStateWithLifecycle()
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        viewModel.read(uris.map { it.toString() }, emptyList())
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        tree?.let { viewModel.read(emptyList(), listOf(it.toString())) }
    }
    val state = current ?: return
    Dialog(onDismissRequest = viewModel::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LibraryImportSheet(
            state,
            LibraryImportActions(
                onChooseFiles = { pickFiles.launch(arrayOf(ZIP, ALL)) },
                onChooseFolder = { pickFolder.launch(null) },
                onOptions = viewModel::setOptions,
                onImport = viewModel::import,
                onStop = viewModel::stop,
                onRestart = viewModel::restart,
                onClose = viewModel::close,
            ),
        )
    }
}

/**
 * Import from other services (SPEC §7.18.9, as iOS's "Import Library"): Google Takeout, iCloud Photos, Facebook and
 * Instagram exports, with how to get them, what they hold and the options, then the import and "Welcome home".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryImportSheet(state: LibraryImportState, actions: LibraryImportActions, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.library_import_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onClose) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.card_import_close))
                    }
                },
            )
        },
        bottomBar = { BottomBar(state, actions) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (state) {
                is LibraryImportState.Start -> Start(state, actions)

                is LibraryImportState.Reading -> Reading(state.found)

                is LibraryImportState.Ready -> Ready(state, actions)

                is LibraryImportState.Importing -> if (state.progress.isRunning) {
                    Running(state.progress)
                } else {
                    WelcomeHome(state.progress)
                }
            }
        }
    }
}

@Composable
private fun Start(state: LibraryImportState.Start, actions: LibraryImportActions) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.library_import_heading), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.library_import_intro), style = MaterialTheme.typography.bodyMedium)
        Instruction(
            stringResource(R.string.library_import_source_google),
            stringResource(R.string.library_import_how_google),
        )
        Instruction(
            stringResource(R.string.library_import_source_icloud),
            stringResource(R.string.library_import_how_icloud),
        )
        Instruction(
            stringResource(R.string.library_import_source_meta),
            stringResource(R.string.library_import_how_meta),
        )
        if (state.failed) {
            Text(
                stringResource(R.string.library_import_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Button(onClick = actions.onChooseFiles, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.FolderZip, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text(stringResource(R.string.library_import_choose_files))
        }
        OutlinedButton(onClick = actions.onChooseFolder, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text(stringResource(R.string.library_import_choose_folder))
        }
    }
}

@Composable
private fun Instruction(title: String, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Reading(found: Int) {
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Text(
            pluralStringResource(R.plurals.library_import_reading, found, found),
            Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun Ready(state: LibraryImportState.Ready, actions: LibraryImportActions) {
    val plan = state.plan
    val options = state.options
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Section(stringResource(R.string.library_import_found))
        Counts(plan)
        Sources(plan.sources.map { it.first })
        if (plan.items.isEmpty()) {
            Text(
                stringResource(R.string.library_import_nothing),
                Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LeftOut(plan)
        Section(stringResource(R.string.library_import_upload_to))
        OutlinedTextField(
            value = options.destination,
            onValueChange = { actions.onOptions(options.copy(destination = it)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Option(R.string.library_import_folder_per_service, options.folderPerSource) {
            actions.onOptions(options.copy(folderPerSource = it))
        }
        Option(R.string.library_import_folder_per_year, options.yearSubfolders) {
            actions.onOptions(options.copy(yearSubfolders = it))
        }
        Option(R.string.library_import_albums, options.createAlbums) {
            actions.onOptions(options.copy(createAlbums = it))
        }
        Option(R.string.library_import_favorites, options.favorites) { actions.onOptions(options.copy(favorites = it)) }
        Option(R.string.library_import_captions, options.captionsAsComments) {
            actions.onOptions(options.copy(captionsAsComments = it))
        }
        Option(R.string.library_import_metadata, options.addMissingMetadata) {
            actions.onOptions(options.copy(addMissingMetadata = it))
        }
        Option(R.string.library_import_archive, options.hiddenToArchive) {
            actions.onOptions(options.copy(hiddenToArchive = it))
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        Modifier.padding(top = 20.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun Counts(plan: ImportPlan) {
    val count = plan.items.size
    Line(stringResource(R.string.library_import_photos_videos), count.toString())
    Line(stringResource(R.string.library_import_album_count), plan.albums.size.toString())
    plan.years()?.let { years ->
        val text = if (years.first == years.last) "${years.first}" else "${years.first}–${years.last}"
        Line(stringResource(R.string.library_import_years), text)
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Sources(sources: List<ImportSourceKind>) {
    if (sources.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        sources.forEach { AssistChip(onClick = {}, label = { Text(sourceName(it)) }) }
    }
}

@Composable
private fun sourceName(source: ImportSourceKind): String = stringResource(
    when (source) {
        ImportSourceKind.GOOGLE_PHOTOS -> R.string.library_import_source_google
        ImportSourceKind.ICLOUD_PHOTOS -> R.string.library_import_source_icloud
        ImportSourceKind.FACEBOOK -> R.string.library_import_source_facebook
        ImportSourceKind.INSTAGRAM -> R.string.library_import_source_instagram
        ImportSourceKind.FILES -> R.string.library_import_source_files
    },
)

@Composable
private fun LeftOut(plan: ImportPlan) {
    if (plan.skipped.isEmpty()) return
    Section(stringResource(R.string.library_import_left_out))
    ImportSkipReason.entries.forEach { reason ->
        val count = plan.skipped[reason] ?: return@forEach
        Column(Modifier.padding(vertical = 4.dp)) {
            Line(reasonText(reason), count.toString())
            plan.skippedExamples[reason]?.takeIf { it.isNotEmpty() }?.let { examples ->
                Text(
                    examples.joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun reasonText(reason: ImportSkipReason): String = stringResource(
    when (reason) {
        ImportSkipReason.DELETED -> R.string.library_import_skip_deleted
        ImportSkipReason.MESSAGES -> R.string.library_import_skip_messages
        ImportSkipReason.MISSING_FILE -> R.string.library_import_skip_missing
        ImportSkipReason.UNSUPPORTED_TYPE -> R.string.library_import_skip_unsupported
        ImportSkipReason.UNREADABLE_INDEX -> R.string.library_import_skip_unreadable
        ImportSkipReason.LISTED_WITHOUT_FILE -> R.string.library_import_skip_listed
    },
)

@Composable
private fun Option(label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun Running(progress: LibraryImportProgress) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text(stringResource(R.string.library_import_running), style = MaterialTheme.typography.titleLarge)
        LinearProgressIndicator(
            progress = { if (progress.total == 0) 1f else progress.processed.toFloat() / progress.total },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.library_import_processed, progress.processed, progress.total),
            style = MaterialTheme.typography.bodyMedium,
        )
        progress.currentName?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Line(stringResource(R.string.library_import_queued), progress.queued.toString())
        Line(stringResource(R.string.library_import_already_there), progress.duplicates.toString())
        if (progress.failed > 0) Line(stringResource(R.string.library_import_failed_files), progress.failed.toString())
        Text(
            stringResource(R.string.library_import_background),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun WelcomeHome(progress: LibraryImportProgress) {
    val plan = progress.plan
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 24.dp),
    ) {
        when (progress.phase) {
            LibraryImportProgress.Phase.FINISHED -> {
                Icon(
                    Icons.Outlined.CloudDone,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(HERO.dp).align(Alignment.CenterHorizontally),
                )
                Text(
                    stringResource(R.string.library_import_welcome_home),
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                val home = progress.queued + progress.duplicates
                Text(
                    pluralStringResource(R.plurals.library_import_home_count, home, home),
                    Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Text(
                    if (progress.nothingLost) {
                        stringResource(R.string.library_import_nothing_lost)
                    } else {
                        val lost = progress.notImported
                        pluralStringResource(R.plurals.library_import_not_imported, lost, lost)
                    },
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = if (progress.nothingLost) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                )
            }

            else -> Text(
                stopText(progress),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Sources(plan.sources.map { it.first })
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Line(stringResource(R.string.library_import_queued), progress.queued.toString())
        Line(stringResource(R.string.library_import_already_there), progress.duplicates.toString())
        Line(
            stringResource(R.string.library_import_copies_once),
            (plan.duplicatesInExport + plan.duplicatesAcrossSources).toString(),
        )
        Line(stringResource(R.string.library_import_album_count), progress.albums.toString())
        Line(stringResource(R.string.library_import_favorites_kept), progress.favorites.toString())
        Line(stringResource(R.string.library_import_captions_kept), progress.captions.toString())
        Line(stringResource(R.string.library_import_dates_back), progress.metadataAdded.toString())
        Line(stringResource(R.string.library_import_archived), progress.archived.toString())
        if (progress.failed > 0) Line(stringResource(R.string.library_import_failed_files), progress.failed.toString())
        LeftOut(plan)
    }
}

@Composable
private fun stopText(progress: LibraryImportProgress): String = stringResource(
    when (progress.stopReason) {
        null -> R.string.library_import_stopped
        LibraryImportProgress.StopReason.OFFLINE -> R.string.library_import_stopped_offline
        LibraryImportProgress.StopReason.LOGIN -> R.string.library_import_stopped_login
        LibraryImportProgress.StopReason.NO_SPACE -> R.string.library_import_stopped_space
        LibraryImportProgress.StopReason.OTHER -> R.string.library_import_stopped_other
    },
)

@Composable
private fun BottomBar(state: LibraryImportState, actions: LibraryImportActions) {
    val button: Pair<Int, () -> Unit> = when (state) {
        is LibraryImportState.Ready -> R.string.library_import_import to actions.onImport

        is LibraryImportState.Importing -> if (state.progress.isRunning) {
            R.string.library_import_stop to actions.onStop
        } else {
            R.string.library_import_again to actions.onRestart
        }

        else -> return
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp, 12.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            Button(
                onClick = button.second,
                enabled = state !is LibraryImportState.Ready || state.canImport,
            ) { Text(stringResource(button.first)) }
        }
    }
}

private const val ZIP = "application/zip"
private const val ALL = "*/*"
private const val HERO = 64
