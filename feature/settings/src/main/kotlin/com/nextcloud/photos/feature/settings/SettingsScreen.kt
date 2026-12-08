/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.model.ColorMode
import com.nextcloud.photos.core.model.LoadOriginals
import com.nextcloud.photos.core.model.ThemeMode

/** The main settings list (SPEC §7.25); sections are added per milestone. */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onBack: () -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenServerInfo: () -> Unit,
    onOpenAbout: () -> Unit,
    onThemeSelected: (ThemeMode) -> Unit,
    onColorsSelected: (ColorMode) -> Unit,
    onExportDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
    onStackSimilar: (Boolean) -> Unit = {},
    onShowMemories: (Boolean) -> Unit = {},
    onOpenTimelineFolders: () -> Unit = {},
    onLoadOriginals: (LoadOriginals) -> Unit = {},
    onOpenStorage: () -> Unit = {},
    onOpenBackup: (() -> Unit)? = null,
) {
    var themeDialog by rememberSaveable { mutableStateOf(false) }
    var originalsDialog by rememberSaveable { mutableStateOf(false) }
    var colorsDialog by rememberSaveable { mutableStateOf(false) }
    SettingsPage(title = stringResource(R.string.settings_title), onBack = onBack, modifier = modifier) {
        sectionHeader(R.string.settings_section_accounts)
        item {
            ListItem(
                headlineContent = { Text(state.current?.label.orEmpty()) },
                supportingContent = {
                    Text(
                        pluralStringResource(
                            R.plurals.settings_accounts_summary,
                            state.accounts.size,
                            state.accounts.size,
                        ),
                    )
                },
                leadingContent = { Icon(Icons.Outlined.AccountCircle, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenAccounts),
            )
        }
        sectionHeader(R.string.settings_section_library)
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_timeline_folders)) },
                supportingContent = { Text(state.features?.photos?.sourceFolders.orEmpty().joinToString(", ")) },
                leadingContent = { Icon(Icons.Outlined.Folder, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenTimelineFolders),
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_show_memories)) },
                supportingContent = { Text(stringResource(R.string.settings_show_memories_summary)) },
                leadingContent = { Icon(Icons.Outlined.AutoAwesome, contentDescription = null) },
                trailingContent = { Switch(checked = state.settings.showMemories, onCheckedChange = null) },
                modifier = Modifier.toggleable(
                    value = state.settings.showMemories,
                    role = Role.Switch,
                    onValueChange = onShowMemories,
                ),
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_stack_similar)) },
                supportingContent = { Text(stringResource(R.string.settings_stack_similar_summary)) },
                leadingContent = { Icon(Icons.Outlined.Layers, contentDescription = null) },
                trailingContent = { Switch(checked = state.settings.stackSimilar, onCheckedChange = null) },
                modifier = Modifier.toggleable(
                    value = state.settings.stackSimilar,
                    role = Role.Switch,
                    onValueChange = onStackSimilar,
                ),
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_load_originals)) },
                supportingContent = { Text(stringResource(state.settings.loadOriginals.label())) },
                leadingContent = { Icon(Icons.Outlined.HighQuality, contentDescription = null) },
                modifier = Modifier.clickable { originalsDialog = true },
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.storage_title)) },
                supportingContent = { Text(stringResource(R.string.settings_storage_summary)) },
                leadingContent = { Icon(Icons.Outlined.Storage, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenStorage),
            )
        }
        onOpenBackup?.let { open ->
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_backup)) },
                    supportingContent = { Text(stringResource(R.string.settings_backup_summary)) },
                    leadingContent = { Icon(Icons.Outlined.Backup, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = open),
                )
            }
        }
        sectionHeader(R.string.settings_section_appearance)
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_theme)) },
                supportingContent = { Text(stringResource(state.settings.theme.label())) },
                leadingContent = { Icon(Icons.Outlined.DarkMode, contentDescription = null) },
                modifier = Modifier.clickable { themeDialog = true },
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_colors)) },
                    supportingContent = { Text(stringResource(state.settings.colors.label())) },
                    leadingContent = { Icon(Icons.Outlined.Palette, contentDescription = null) },
                    modifier = Modifier.clickable { colorsDialog = true },
                )
            }
        }
        sectionHeader(R.string.settings_section_advanced)
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_server_info)) },
                supportingContent = { Text(stringResource(R.string.settings_server_info_summary)) },
                leadingContent = { Icon(Icons.Outlined.Dns, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenServerInfo),
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_export_diagnostics)) },
                supportingContent = { Text(stringResource(R.string.settings_export_diagnostics_summary)) },
                leadingContent = { Icon(Icons.Outlined.BugReport, contentDescription = null) },
                trailingContent = { if (state.exporting) CircularProgressIndicator() },
                modifier = Modifier.clickable(enabled = !state.exporting, onClick = onExportDiagnostics),
            )
        }
        sectionHeader(R.string.settings_section_about)
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_about)) },
                leadingContent = { Icon(Icons.Outlined.Info, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenAbout),
            )
        }
    }
    if (themeDialog) {
        ChoiceDialog(
            title = R.string.settings_theme,
            options = ThemeMode.entries,
            selected = state.settings.theme,
            label = { stringResource(it.label()) },
            onSelected = {
                themeDialog = false
                onThemeSelected(it)
            },
            onDismiss = { themeDialog = false },
        )
    }
    if (originalsDialog) {
        ChoiceDialog(
            title = R.string.settings_load_originals,
            options = LoadOriginals.entries,
            selected = state.settings.loadOriginals,
            label = { stringResource(it.label()) },
            onSelected = {
                originalsDialog = false
                onLoadOriginals(it)
            },
            onDismiss = { originalsDialog = false },
        )
    }
    if (colorsDialog) {
        ChoiceDialog(
            title = R.string.settings_colors,
            options = ColorMode.entries,
            selected = state.settings.colors,
            label = { stringResource(it.label()) },
            onSelected = {
                colorsDialog = false
                onColorsSelected(it)
            },
            onDismiss = { colorsDialog = false },
        )
    }
}

@Composable
internal fun <T> ChoiceDialog(
    title: Int,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelected: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column {
                options.forEach { option ->
                    ListItem(
                        headlineContent = { Text(label(option)) },
                        leadingContent = { RadioButton(selected = option == selected, onClick = null) },
                        modifier = Modifier.selectable(option == selected, role = Role.RadioButton) {
                            onSelected(option)
                        },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel)) } },
    )
}

private fun ThemeMode.label() = when (this) {
    ThemeMode.SYSTEM -> R.string.settings_theme_system
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
}

private fun LoadOriginals.label() = when (this) {
    LoadOriginals.WIFI -> R.string.settings_load_originals_wifi
    LoadOriginals.ALWAYS -> R.string.settings_load_originals_always
    LoadOriginals.NEVER -> R.string.settings_load_originals_never
}

private fun ColorMode.label() = when (this) {
    ColorMode.SERVER -> R.string.settings_colors_server
    ColorMode.DEVICE -> R.string.settings_colors_device
}

@ThemePreviews
@Composable
private fun SettingsScreenPreview() {
    PhotosTheme {
        SettingsScreen(
            state = SettingsUiState(settings = AppSettings()),
            onBack = {},
            onOpenAccounts = {},
            onOpenServerInfo = {},
            onOpenAbout = {},
            onThemeSelected = {},
            onColorsSelected = {},
            onExportDiagnostics = {},
        )
    }
}
