/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.login

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nextcloud.android.common.ui.login.LoginFlowScreen
import com.nextcloud.android.common.ui.login.model.LoginFlowEvent
import com.nextcloud.android.common.ui.login.viewmodel.LoginFlowViewModel
import com.nextcloud.android.common.ui.login.viewmodel.LoginFlowViewModelFactory
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.designsystem.ThemePreviews
import com.nextcloud.photos.core.model.Account
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * Sign-in: the android-common Login Flow v2 screen, QR code scanning and nc://login links (SPEC §5.1).
 *
 * @param loginLink an nc://login link the app was opened with, shown for confirmation first
 * @param onSignedIn called once with the new (now current) account
 */
@Composable
fun LoginRoute(
    onSignedIn: (Account) -> Unit,
    modifier: Modifier = Modifier,
    loginLink: String? = null,
    viewModel: LoginViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val flowViewModel: LoginFlowViewModel = viewModel(
        factory = LoginFlowViewModelFactory {
            EntryPointAccessors.fromApplication(context, LoginEntryPoint::class.java).loginFlowClient()
        },
    )

    LaunchedEffect(loginLink) { loginLink?.let(viewModel::onLoginLink) }
    // A managed server (MDM): fill in the address and start the login right away.
    LaunchedEffect(state.managedServerUrl) {
        state.managedServerUrl?.let { url ->
            flowViewModel.onEvent(LoginFlowEvent.ServerAddressChanged(url))
            flowViewModel.onEvent(LoginFlowEvent.LogIn)
        }
    }
    LaunchedEffect(state.signedIn) { state.signedIn?.let(onSignedIn) }

    if (state.scanning) {
        QrScanner(onResult = viewModel::onLoginLink, onClose = viewModel::onCloseScanner, modifier = modifier)
        return
    }

    Surface(modifier = modifier.fillMaxSize()) {
        LoginFlowScreen(
            viewModel = flowViewModel,
            onLoginCompleted = viewModel::onLoginFlowCompleted,
            onScanQrCode = viewModel::onScanQrCode,
            header = {
                LoginHeader()
                if (state.filesAppAvailable) {
                    val activity = LocalActivity.current
                    FilledTonalButton(onClick = { activity?.let(viewModel::onUseFilesApp) }) {
                        Text(stringResource(R.string.login_use_files_app))
                    }
                    Text(
                        stringResource(R.string.login_or),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
    }
    LoginDialogs(
        state = state,
        onConfirm = viewModel::onConfirm,
        onDismissConfirmation = viewModel::onDismissConfirmation,
        onDismissError = viewModel::onDismissError,
    )
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface LoginEntryPoint {
    fun loginFlowClient(): LibraryLoginFlowClient
}

@Composable
private fun LoginHeader() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.login_title), style = MaterialTheme.typography.headlineLarge)
        Text(
            stringResource(R.string.login_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** Confirmation of QR codes and links, progress while signing in, and errors. */
@Composable
internal fun LoginDialogs(
    state: LoginUiState,
    onConfirm: () -> Unit,
    onDismissConfirmation: () -> Unit,
    onDismissError: () -> Unit,
) {
    state.confirmation?.let { confirmation ->
        AlertDialog(
            onDismissRequest = onDismissConfirmation,
            title = { Text(stringResource(R.string.login_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.login_confirm_message, confirmation.serverHost, confirmation.loginName),
                    )
                    if (confirmation.isInsecure) {
                        Text(stringResource(R.string.login_confirm_insecure), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.login_confirm_action)) } },
            dismissButton = {
                TextButton(onClick = onDismissConfirmation) { Text(stringResource(R.string.login_cancel)) }
            },
        )
    }
    if (state.signingIn) {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            text = {
                Box(Modifier, contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.login_signing_in))
                    }
                }
            },
        )
    }
    state.error?.let { error ->
        AlertDialog(
            onDismissRequest = onDismissError,
            title = { Text(stringResource(R.string.login_error_title)) },
            text = { Text(stringResource(error.messageRes())) },
            confirmButton = { TextButton(onClick = onDismissError) { Text(stringResource(R.string.login_error_ok)) } },
        )
    }
}

private fun SignInError.messageRes(): Int = when (this) {
    SignInError.UNREACHABLE -> R.string.login_error_unreachable
    SignInError.UNTRUSTED_CERTIFICATE -> R.string.login_error_untrusted_certificate
    SignInError.UNAUTHORIZED -> R.string.login_error_unauthorized
    SignInError.MAINTENANCE -> R.string.login_error_maintenance
    SignInError.NOT_NEXTCLOUD -> R.string.login_error_not_nextcloud
    SignInError.UNSUPPORTED_VERSION -> R.string.login_error_unsupported_version
    SignInError.INVALID_LINK -> R.string.login_error_invalid_link
    SignInError.FILES_APP_TOO_OLD -> R.string.login_error_files_app_too_old
    SignInError.SERVER_NOT_ALLOWED -> R.string.login_error_server_not_allowed
    SignInError.OTHER -> R.string.login_error_other
}

@ThemePreviews
@Composable
private fun ConfirmationPreview() {
    PhotosTheme {
        LoginDialogs(
            state = LoginUiState(confirmation = LoginConfirmation("http://cloud.example.com", "alice", "secret")),
            onConfirm = {},
            onDismissConfirmation = {},
            onDismissError = {},
        )
    }
}
