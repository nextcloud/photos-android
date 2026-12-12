/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.model.PushAvailability
import com.nextcloud.photos.core.model.PushRegistrationState
import com.nextcloud.photos.core.model.PushTransportKind

@Composable
fun NotificationsRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: NotificationsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.refresh()
        // Asked before and refused for good: only the system settings can turn it on.
        if (!granted && activity != null && !activity.shouldShowRationale()) openNotificationSettings(context)
    }
    // Turning on the photo of the day asks for permission to notify first (as iOS).
    val askForDaily = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.refresh()
        viewModel.setPhotoOfTheDay(enabled = true, granted = granted)
    }
    // The same for the app's own On this day notification.
    val askForOnThisDay = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.refresh()
        viewModel.setOnThisDay(enabled = true, granted = granted)
    }
    NotificationsScreen(
        state = state,
        onBack = onBack,
        onAllow = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !context.notificationsTurnedOff()) {
                ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                openNotificationSettings(context)
            }
        },
        onOpenCategories = { openNotificationSettings(context) },
        onOnThisDay = { enabled ->
            // The server's switch needs no permission here: the server sends it, the push asks for it.
            val allowed = state.allowed || !state.onThisDayOnDevice
            switchAsking(context, enabled, allowed, askForOnThisDay::launch, viewModel::setOnThisDay)
        },
        onChooseProvider = { activity?.let(viewModel::chooseProvider) },
        onPhotoOfTheDay = { enabled ->
            switchAsking(context, enabled, state.allowed, askForDaily::launch, viewModel::setPhotoOfTheDay)
        },
        onPhotoOfTheDayTime = viewModel::setPhotoOfTheDayTime,
        modifier = modifier,
        sharedAlbums = { SharedAlbumsSwitchRoute() },
    )
}

/** Settings › Notifications (SPEC §7.21): permission, channels, the server's On this day, push per account. */
@Composable
fun NotificationsScreen(
    state: NotificationsUiState,
    onBack: () -> Unit,
    onAllow: () -> Unit,
    onOpenCategories: () -> Unit,
    onOnThisDay: (Boolean) -> Unit,
    onChooseProvider: () -> Unit,
    modifier: Modifier = Modifier,
    onPhotoOfTheDay: (Boolean) -> Unit = {},
    onPhotoOfTheDayTime: (Int) -> Unit = {},
    /** The "Shared albums" switch (SH-9), with its own state. */
    sharedAlbums: (@Composable () -> Unit)? = null,
) {
    var pickTime by rememberSaveable { mutableStateOf(false) }
    SettingsPage(title = stringResource(R.string.notifications_title), onBack = onBack, modifier = modifier) {
        if (!state.allowed) {
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.notifications_off)) },
                    supportingContent = { Text(stringResource(R.string.notifications_off_summary)) },
                    leadingContent = { Icon(Icons.Outlined.NotificationsOff, contentDescription = null) },
                    trailingContent = {
                        Button(onClick = onAllow) { Text(stringResource(R.string.notifications_allow)) }
                    },
                )
            }
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.notifications_categories)) },
                supportingContent = { Text(stringResource(R.string.notifications_categories_summary)) },
                leadingContent = { Icon(Icons.Outlined.Tune, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenCategories),
            )
        }
        state.onThisDay?.let { enabled ->
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.notifications_on_this_day)) },
                    supportingContent = {
                        Text(
                            stringResource(
                                when {
                                    state.onThisDayDenied -> R.string.notifications_photo_of_the_day_denied
                                    state.onThisDayOnDevice -> R.string.notifications_on_this_day_on_device_summary
                                    else -> R.string.notifications_on_this_day_summary
                                },
                            ),
                            color = if (state.onThisDayDenied) MaterialTheme.colorScheme.error else Color.Unspecified,
                        )
                    },
                    leadingContent = { Icon(Icons.Outlined.CalendarMonth, contentDescription = null) },
                    trailingContent = { Switch(checked = enabled, onCheckedChange = null) },
                    modifier = Modifier.toggleable(value = enabled, role = Role.Switch, onValueChange = onOnThisDay),
                )
            }
        }
        photoOfTheDay(state, onPhotoOfTheDay, onPickTime = { pickTime = true })
        sharedAlbums?.let { switch -> item(key = "shared-albums") { switch() } }
        sectionHeader(R.string.notifications_section_push)
        item {
            ListItem(
                headlineContent = { Text(stringResource(state.transport.title())) },
                supportingContent = { Text(state.availability.summary(state.transport)) },
                leadingContent = { Icon(Icons.Outlined.CloudSync, contentDescription = null) },
                modifier = if (state.canChooseProvider) Modifier.clickable(onClick = onChooseProvider) else Modifier,
            )
        }
        if (state.availability is PushAvailability.Ready) {
            state.accounts.forEach { account ->
                item(key = "account-${account.label}") {
                    ListItem(
                        headlineContent = { Text(account.label) },
                        supportingContent = { Text(stringResource(account.state.summary(state.transport))) },
                        leadingContent = { Icon(Icons.Outlined.AccountCircle, contentDescription = null) },
                    )
                }
            }
        }
    }
    if (pickTime) {
        PhotoOfTheDayTimeDialog(
            minutes = state.photoOfTheDay.minutes,
            onDismiss = { pickTime = false },
            onConfirm = {
                pickTime = false
                onPhotoOfTheDayTime(it)
            },
        )
    }
}

private fun PushTransportKind.title() = when (this) {
    PushTransportKind.FIREBASE -> R.string.notifications_push_firebase
    PushTransportKind.UNIFIED_PUSH -> R.string.notifications_push_unified
}

@Composable
private fun PushAvailability.summary(transport: PushTransportKind): String = when (this) {
    is PushAvailability.Ready -> provider?.let { stringResource(R.string.notifications_push_distributor, it) }
        ?: stringResource(
            if (transport == PushTransportKind.FIREBASE) {
                R.string.notifications_push_firebase_ready
            } else {
                R.string.notifications_push_ready
            },
        )

    PushAvailability.NotConfigured -> stringResource(R.string.notifications_push_not_configured)

    PushAvailability.NoPlayServices -> stringResource(R.string.notifications_push_no_play_services)

    is PushAvailability.NoDistributor -> stringResource(
        if (installed) R.string.notifications_push_choose_distributor else R.string.notifications_push_no_distributor,
    )
}

private fun PushRegistrationState.summary(transport: PushTransportKind) = when (this) {
    PushRegistrationState.PENDING -> R.string.notifications_account_pending

    PushRegistrationState.REGISTERED -> R.string.notifications_account_registered

    PushRegistrationState.ACTIVATING -> R.string.notifications_account_activating

    PushRegistrationState.SERVER_UNSUPPORTED -> if (transport == PushTransportKind.UNIFIED_PUSH) {
        R.string.notifications_account_no_web_push
    } else {
        R.string.notifications_account_unsupported
    }

    PushRegistrationState.FILES_APP_ACCOUNT -> R.string.notifications_account_files_app

    PushRegistrationState.FAILED -> R.string.notifications_account_failed
}

/**
 * Turns one of the app's own notifications on or off (as iOS): on asks for permission first where it is missing
 * ([ask] with the permission), and where asking does nothing any more it stays off ([set] with granted false).
 */
private fun switchAsking(
    context: Context,
    enabled: Boolean,
    allowed: Boolean,
    ask: (String) -> Unit,
    set: (enabled: Boolean, granted: Boolean) -> Unit,
) {
    when {
        !enabled || allowed -> set(enabled, true)

        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !context.notificationsTurnedOff() ->
            ask(Manifest.permission.POST_NOTIFICATIONS)

        else -> set(true, false)
    }
}

private fun Activity.shouldShowRationale(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
    shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)

/** Granted, but switched off in the system settings: asking again does nothing. */
private fun Context.notificationsTurnedOff(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

private fun openNotificationSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

@ThemePreviews
@Composable
private fun NotificationsScreenPreview() {
    PhotosTheme {
        NotificationsScreen(
            state = NotificationsUiState(
                allowed = false,
                accounts = listOf(AccountPush("alice@cloud.example.com", PushRegistrationState.REGISTERED)),
                onThisDay = true,
            ),
            onBack = {},
            onAllow = {},
            onOpenCategories = {},
            onOnThisDay = {},
            onChooseProvider = {},
        )
    }
}
