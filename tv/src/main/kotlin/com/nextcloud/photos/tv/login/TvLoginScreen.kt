/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.login

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.nextcloud.photos.core.network.CertificateDetails
import com.nextcloud.photos.tv.R
import com.nextcloud.photos.tv.ui.TvMessage

/** The TV's login (SPEC §9): the address, then the QR code to scan with a phone. */
@Composable
fun TvLoginScreen(state: TvLoginUiState, certificate: CertificateDetails?, actions: TvLoginActions) {
    Box(Modifier.fillMaxSize().padding(horizontal = 80.dp, vertical = 48.dp), contentAlignment = Alignment.Center) {
        when (val step = state.step) {
            TvLoginStep.Address -> AddressForm(state, actions)

            is TvLoginStep.ConfirmUnencrypted -> TvMessage(
                title = stringResource(R.string.tv_login_unencrypted_title),
                text = stringResource(R.string.tv_login_unencrypted_message, step.host),
                primary = stringResource(R.string.tv_login_connect) to actions.onConfirmUnencrypted,
                secondary = stringResource(R.string.tv_cancel) to actions.onBack,
            )

            TvLoginStep.Connecting -> TvMessage(stringResource(R.string.tv_login_connecting))

            is TvLoginStep.Waiting -> QrStep(step, actions)

            TvLoginStep.SigningIn -> TvMessage(stringResource(R.string.tv_login_signing_in))
        }
        if (certificate != null) {
            TvMessage(
                title = stringResource(R.string.tv_certificate_title),
                text = stringResource(R.string.tv_certificate_message, certificate.subject, certificate.sha256),
                primary = stringResource(R.string.tv_certificate_trust) to { actions.onCertificate(true) },
                secondary = stringResource(R.string.tv_cancel) to { actions.onCertificate(false) },
            )
        }
    }
}

@Composable
private fun AddressForm(state: TvLoginUiState, actions: TvLoginActions) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(horizontalArrangement = Arrangement.spacedBy(64.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(INTRO_WIDTH.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.tv_app_name), style = MaterialTheme.typography.displaySmall)
            Text(stringResource(R.string.tv_login_intro), style = MaterialTheme.typography.bodyLarge)
        }
        Column(Modifier.width(FORM_WIDTH.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(
                value = state.address,
                onValueChange = actions.onAddressChange,
                label = { androidx.compose.material3.Text(stringResource(R.string.tv_login_address)) },
                placeholder = { androidx.compose.material3.Text("cloud.example.com") },
                singleLine = true,
                enabled = state.managedServerUrl == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { actions.onContinue() }),
                modifier = Modifier.focusRequester(focus),
            )
            state.error?.let { Text(errorText(it), color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Button(onClick = actions.onContinue, enabled = state.address.isNotBlank()) {
                    Text(stringResource(R.string.tv_login_continue))
                }
                actions.onCancel?.let { cancel ->
                    OutlinedButton(onClick = cancel) { Text(stringResource(R.string.tv_cancel)) }
                }
            }
        }
    }
}

@Composable
private fun QrStep(step: TvLoginStep.Waiting, actions: TvLoginActions) {
    val context = LocalContext.current
    val code = remember(step.loginUrl) {
        // The TV's name rides along in the fragment, which the server never sees: the phone app asks "Sign in
        // Living room TV?" with it.
        QrCode.bitmap(QrCode.loginText(step.loginUrl, deviceName(context))).asImageBitmap()
    }
    Row(horizontalArrangement = Arrangement.spacedBy(64.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(
            code,
            contentDescription = stringResource(R.string.tv_login_qr_description),
            filterQuality = FilterQuality.None,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(QR_SIZE.dp),
        )
        Column(Modifier.width(FORM_WIDTH.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.tv_login_scan_title), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.tv_login_step_camera))
            Text(stringResource(R.string.tv_login_step_allow, step.host))
            Text(stringResource(R.string.tv_login_step_done))
            // Stock servers have no shorter link or code: the whole link, for a phone without a camera.
            Text(step.loginUrl, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = actions.onBack) { Text(stringResource(R.string.tv_login_other_server)) }
        }
    }
}

@Composable
private fun errorText(error: TvLoginError): String = stringResource(
    when (error) {
        TvLoginError.UNREACHABLE -> R.string.tv_login_error_unreachable
        TvLoginError.UNTRUSTED_CERTIFICATE -> R.string.tv_login_error_certificate
        TvLoginError.NOT_NEXTCLOUD -> R.string.tv_login_error_not_nextcloud
        TvLoginError.UNSUPPORTED_VERSION -> R.string.tv_login_error_version
        TvLoginError.NOT_ALLOWED -> R.string.tv_login_error_not_allowed
        TvLoginError.EXPIRED -> R.string.tv_login_error_expired
        TvLoginError.OTHER -> R.string.tv_login_error_other
    },
)

/** The TV's name as the user set it in the system settings, if any. */
private fun deviceName(context: android.content.Context): String? =
    android.provider.Settings.Global.getString(context.contentResolver, android.provider.Settings.Global.DEVICE_NAME)

private const val INTRO_WIDTH = 420
private const val FORM_WIDTH = 520
private const val QR_SIZE = 360
