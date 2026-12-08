/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenServerInfo: () -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenTimelineFolders: () -> Unit = {},
    onOpenStorage: () -> Unit = {},
    onOpenBackup: (() -> Unit)? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(state.export) {
        state.export?.let { file ->
            shareDiagnostics(context, file)
            viewModel.onExportShared()
        }
    }
    SettingsScreen(
        state = state,
        onBack = onBack,
        onOpenAccounts = onOpenAccounts,
        onOpenServerInfo = onOpenServerInfo,
        onOpenAbout = onOpenAbout,
        onThemeSelected = viewModel::setTheme,
        onColorsSelected = viewModel::setColors,
        onExportDiagnostics = { viewModel.exportDiagnostics(context.appVersion()) },
        onStackSimilar = viewModel::setStackSimilar,
        onShowMemories = viewModel::setShowMemories,
        onOpenTimelineFolders = onOpenTimelineFolders,
        onLoadOriginals = viewModel::setLoadOriginals,
        onOpenStorage = onOpenStorage,
        onOpenBackup = onOpenBackup,
        modifier = modifier,
    )
}

@Composable
fun AccountsRoute(
    onBack: () -> Unit,
    onAddAccount: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AccountsScreen(
        accounts = state.accounts,
        current = state.current,
        onBack = onBack,
        onSwitch = viewModel::switchTo,
        onAdd = onAddAccount,
        onRemove = viewModel::remove,
        modifier = modifier,
    )
}

@Composable
fun ServerInfoRoute(onBack: () -> Unit, modifier: Modifier = Modifier, viewModel: SettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ServerInfoScreen(
        features = state.features,
        refreshing = state.refreshingFeatures,
        onBack = onBack,
        onRefresh = viewModel::refreshFeatures,
        modifier = modifier,
    )
}

@Composable
fun AboutRoute(onBack: () -> Unit, onOpenLicenses: () -> Unit, modifier: Modifier = Modifier) {
    AboutScreen(
        appVersion = LocalContext.current.appVersion(),
        onBack = onBack,
        onOpenLicenses = onOpenLicenses,
        modifier = modifier,
    )
}

private fun Context.appVersion(): String =
    runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()

/** Shares the zip through the app's FileProvider ("<applicationId>.files", cache/diagnostics). */
private fun shareDiagnostics(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("application/zip")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, context.getString(R.string.export_share_title)))
}
