/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.login.tv

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.feature.login.QrScanner
import com.nextcloud.photos.feature.login.R

/** Settings › Set up a TV (SPEC §9): scan the TV's code, confirm, allow access in the browser. */
@Composable
fun TvSetupRoute(onClose: () -> Unit, modifier: Modifier = Modifier, viewModel: TvSetupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(state.open) {
        val url = state.open ?: return@LaunchedEffect
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        } catch (_: ActivityNotFoundException) {
            // No browser: nothing to open the page with.
        }
        viewModel.onOpened()
    }
    TvSetupScreen(
        state = state,
        onScanned = viewModel::onScanned,
        onConfirm = viewModel::onConfirm,
        onScanAgain = viewModel::onScanAgain,
        onClose = onClose,
        modifier = modifier,
    )
}

@Composable
fun TvSetupScreen(
    state: TvSetupUiState,
    onScanned: (String) -> Unit,
    onConfirm: () -> Unit,
    onScanAgain: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (val step = state.step) {
        TvSetupStep.Scanning -> QrScanner(onResult = onScanned, onClose = onClose, modifier = modifier)

        is TvSetupStep.Confirm -> {
            Box(modifier.fillMaxSize())
            AlertDialog(
                onDismissRequest = onScanAgain,
                title = {
                    Text(
                        step.link.deviceName?.let { stringResource(R.string.tv_setup_confirm_title, it) }
                            ?: stringResource(R.string.tv_setup_confirm_title_unnamed),
                    )
                },
                text = {
                    Text(
                        stringResource(
                            R.string.tv_setup_confirm_message,
                            step.account.displayName,
                            step.account.serverUrl.substringAfter("://"),
                        ),
                    )
                },
                confirmButton = { Button(onClick = onConfirm) { Text(stringResource(R.string.tv_setup_continue)) } },
                dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.tv_setup_cancel)) } },
            )
        }

        is TvSetupStep.NotOurs -> Message(
            text = stringResource(
                if (step.serverOfTv) R.string.tv_setup_other_server else R.string.tv_setup_not_a_tv,
            ),
            primary = stringResource(R.string.tv_setup_scan_again) to onScanAgain,
            secondary = stringResource(R.string.tv_setup_cancel) to onClose,
            modifier = modifier,
        )

        TvSetupStep.Opened -> Message(
            text = stringResource(R.string.tv_setup_opened),
            primary = stringResource(R.string.tv_setup_done) to onClose,
            secondary = null,
            modifier = modifier,
        )
    }
}

@Composable
private fun Message(
    text: String,
    primary: Pair<String, () -> Unit>,
    secondary: Pair<String, () -> Unit>?,
    modifier: Modifier,
) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            Button(onClick = primary.second) { Text(primary.first) }
            secondary?.let { (label, onClick) -> TextButton(onClick = onClick) { Text(label) } }
        }
    }
}
