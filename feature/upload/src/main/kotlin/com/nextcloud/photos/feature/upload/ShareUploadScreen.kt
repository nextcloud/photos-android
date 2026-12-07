/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import android.widget.Toast
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * The share target (SPEC §7.17, §7.24): images and videos shared from other apps, with the account (when there are
 * several), the folder and an album to add them to (AL-4, a new one too); the files are copied into the app, then
 * [onDone] closes the share.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareUploadScreen(
    uris: List<String>,
    mimeTypes: List<String?>,
    onDone: () -> Unit,
    viewModel: UploadViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(uris) {
        if (uris.isEmpty()) {
            Toast.makeText(context, R.string.share_nothing, Toast.LENGTH_SHORT).show()
            onDone()
        } else {
            viewModel.open(uris, mimeTypes, copy = true)
        }
    }
    UploadEvents(viewModel) { onDone() }
    val sheet = state.sheet
    if (sheet != null) {
        ModalBottomSheet(
            onDismissRequest = {
                viewModel.dismiss()
                onDone()
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            val actions = sheetActions(viewModel).let { base ->
                base.copy(
                    onDismiss = {
                        base.onDismiss()
                        onDone()
                    },
                )
            }
            UploadSheetContent(sheet, actions, Modifier.navigationBarsPadding())
            UploadSheetDialogs(sheet, actions)
        }
    }
}
