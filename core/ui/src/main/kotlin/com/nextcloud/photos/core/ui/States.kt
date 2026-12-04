/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nextcloud.photos.core.designsystem.StateAction
import com.nextcloud.photos.core.designsystem.StateBanner
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.core.network.NetworkFailure

/** How a server failure is explained (SPEC §6.3). */
private data class FailureText(
    val icon: ImageVector,
    @param:StringRes val title: Int,
    @param:StringRes val message: Int,
    @param:StringRes val banner: Int,
)

private fun NetworkFailure.text(): FailureText = when (this) {
    NetworkFailure.UNREACHABLE -> FailureText(
        Icons.Outlined.CloudOff,
        R.string.state_unreachable_title,
        R.string.state_unreachable_message,
        R.string.state_unreachable_banner,
    )

    NetworkFailure.UNTRUSTED_CERTIFICATE -> FailureText(
        Icons.Outlined.GppMaybe,
        R.string.state_certificate_title,
        R.string.state_certificate_message,
        R.string.state_certificate_banner,
    )

    NetworkFailure.UNAUTHORIZED -> FailureText(
        Icons.Outlined.Key,
        R.string.state_unauthorized_title,
        R.string.state_unauthorized_message,
        R.string.state_unauthorized_banner,
    )

    NetworkFailure.MAINTENANCE -> FailureText(
        Icons.Outlined.Build,
        R.string.state_maintenance_title,
        R.string.state_maintenance_message,
        R.string.state_maintenance_banner,
    )

    NetworkFailure.UNSUPPORTED_VERSION, NetworkFailure.NOT_NEXTCLOUD -> FailureText(
        Icons.Outlined.ErrorOutline,
        R.string.state_unsupported_title,
        R.string.state_unsupported_message,
        R.string.state_unsupported_title,
    )

    NetworkFailure.FILES_APP_TOO_OLD -> FailureText(
        Icons.Outlined.SystemUpdate,
        R.string.state_files_app_title,
        R.string.state_files_app_message,
        R.string.state_files_app_title,
    )

    NetworkFailure.SERVER_NOT_ALLOWED, NetworkFailure.OTHER -> FailureText(
        Icons.Outlined.ErrorOutline,
        R.string.state_other_title,
        R.string.state_other_message,
        R.string.state_other_banner,
    )
}

/** A rejected login is fixed by logging in again; everything else by trying again. */
@Composable
private fun failureAction(failure: NetworkFailure, onRetry: () -> Unit, onLogIn: () -> Unit): StateAction =
    if (failure == NetworkFailure.UNAUTHORIZED) {
        StateAction(stringResource(R.string.state_log_in), onLogIn)
    } else {
        StateAction(stringResource(R.string.state_try_again), onRetry)
    }

/** The whole screen when a server call failed and nothing is saved on the device to show instead. */
@Composable
fun FailureMessage(
    failure: NetworkFailure,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onLogIn: () -> Unit = onRetry,
) {
    val text = failure.text()
    StateMessage(
        icon = text.icon,
        title = stringResource(text.title),
        message = stringResource(text.message),
        action = failureAction(failure, onRetry, onLogIn),
        modifier = modifier,
    )
}

/** A failed sync above content saved on the device. */
@Composable
fun FailureBanner(
    failure: NetworkFailure,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onLogIn: () -> Unit = onRetry,
) {
    val text = failure.text()
    StateBanner(
        icon = text.icon,
        text = stringResource(text.banner),
        action = failureAction(failure, onRetry, onLogIn),
        error = true,
        modifier = modifier,
    )
}

/** "You're offline" above content saved on the device (SPEC §6.3). */
@Composable
fun OfflineBanner(modifier: Modifier = Modifier) {
    StateBanner(Icons.Outlined.CloudOff, stringResource(R.string.state_offline_banner), modifier)
}

/** The device is offline and nothing is saved yet; "Open settings" opens the system's network settings. */
@Composable
fun OfflineMessage(modifier: Modifier = Modifier, onOpenSettings: () -> Unit = rememberOpenNetworkSettings()) {
    StateMessage(
        icon = Icons.Outlined.CloudOff,
        title = stringResource(R.string.state_offline_title),
        message = stringResource(R.string.state_offline_message),
        action = StateAction(stringResource(R.string.state_open_settings), onOpenSettings),
        modifier = modifier,
    )
}

/** Opens the system's Wi-Fi and mobile data settings. */
@Composable
fun rememberOpenNetworkSettings(): () -> Unit {
    val context = LocalContext.current
    return remember(context) {
        {
            val intent = Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
