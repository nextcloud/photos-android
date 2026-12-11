/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.ui.LocalDeviceAuthenticator
import com.nextcloud.photos.core.ui.LocalWallpaperRotation
import com.nextcloud.photos.core.ui.rememberAppLockPrompt
import kotlinx.coroutines.flow.flowOf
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
    onOpenNotifications: () -> Unit = {},
    onSetUpTv: (() -> Unit)? = null,
    onOpenFamily: (() -> Unit)? = null,
    onOpenPartnerSharing: (() -> Unit)? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
    prompts: WeeklyPromptSettingsViewModel = hiltViewModel(),
    family: FamilyLibraryRowViewModel = hiltViewModel(),
    birthdaysViewModel: BirthdaysRowViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val promptState by prompts.state.collectAsStateWithLifecycle()
    val familyFolder by family.folderName.collectAsStateWithLifecycle()
    val birthdaysEnabled by birthdaysViewModel.enabled.collectAsStateWithLifecycle()
    val wallpaper = LocalWallpaperRotation.current
    val rotation by remember(wallpaper) { wallpaper?.config ?: flowOf(null) }.collectAsStateWithLifecycle(null)
    val context = LocalContext.current
    // Turning on the weekly prompt's reminder asks for permission to notify first (as iOS).
    val askForReminder = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        prompts.setReminders(enabled = true, granted = granted)
    }
    val authenticator = LocalDeviceAuthenticator.current
    var deviceSecure by remember { mutableStateOf(authenticator.isAvailable(context)) }
    // Back from the device's settings with a screen lock now.
    LifecycleResumeEffect(Unit) {
        deviceSecure = authenticator.isAvailable(context)
        onPauseOrDispose {}
    }
    // App lock goes on only after the user proved they can unlock it.
    val turnOnAppLock = rememberAppLockPrompt(viewModel.appLock, stringResource(R.string.settings_app_lock_prompt)) {
        if (it) viewModel.setAppLock(true)
    }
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
        onRecognizeContent = viewModel::setRecognizeContent,
        onFindSimilar = viewModel::setFindSimilar,
        onShowMemories = viewModel::setShowMemories,
        onOpenTimelineFolders = onOpenTimelineFolders,
        onLoadOriginals = viewModel::setLoadOriginals,
        onOpenStorage = onOpenStorage,
        onOpenBackup = onOpenBackup,
        onOpenNotifications = onOpenNotifications,
        onSetUpTv = onSetUpTv,
        appLock = AppLockActions(
            deviceSecure = deviceSecure,
            onEnable = turnOnAppLock,
            onDisable = { viewModel.setAppLock(false) },
            onTimeout = viewModel::setAppLockTimeout,
            onHideInRecents = viewModel::setAppLockHideInRecents,
            onOpenSecuritySettings = {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
        ),
        prompts = WeeklyPromptRow(
            config = promptState.first,
            denied = promptState.second,
            onEnabled = prompts::setEnabled,
            onReminders = { on ->
                when {
                    !on || NotificationManagerCompat.from(context).areNotificationsEnabled() -> prompts.setReminders(on)

                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                        askForReminder.launch(Manifest.permission.POST_NOTIFICATIONS)

                    else -> prompts.setReminders(enabled = true, granted = false)
                }
            },
        ),
        wallpaper = rotation?.let { config -> WallpaperRow(config.albumName, config.target) { wallpaper?.stop() } },
        family = onOpenFamily?.let { FamilyLibraryRow(familyFolder, it) },
        birthdays = BirthdaysRow(birthdaysEnabled, birthdaysViewModel::setEnabled),
        onOpenPartnerSharing = onOpenPartnerSharing,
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
