/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.domain.sharing.PublicLinkAvailability
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * "Share as link" for a selection or the viewer's photo (SPEC §7.6 SH-4): explains what is made, then creates an album
 * "Shared on <date>" (or [name], a memory's for ME-4) with the own photos and a public link, and offers Copy, Share
 * and the QR code. The sheet stays open while the server works.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickShareSheet(
    fileIds: List<Long>,
    onDismiss: () -> Unit,
    name: String? = null,
    viewModel: QuickShareViewModel = hiltViewModel(),
) {
    val title = name ?: quickShareTitle(LocalDate.now())
    LaunchedEffect(fileIds) { viewModel.open(fileIds, title) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val working by rememberUpdatedState(state.status == QuickShareUiState.Status.WORKING)
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val shareTitle = stringResource(R.string.albums_share_link)
    val close = {
        viewModel.closed()
        onDismiss()
    }
    ModalBottomSheet(
        onDismissRequest = { if (!working) close() },
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || !working },
        ),
    ) {
        QuickShareContent(
            state = state,
            onCreate = viewModel::create,
            onClose = close,
            onCopyLink = { link ->
                val name = state.albumName.orEmpty()
                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(name, link))) }
            },
            onShareLink = { link ->
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
                context.startActivity(Intent.createChooser(send, shareTitle))
            },
        )
    }
}

/** "Shared on 7 Dec 2026" in the device's language. */
@Composable
fun quickShareTitle(date: LocalDate): String =
    stringResource(R.string.albums_quick_share_name, DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(date))

/** The sheet's content; stateless for previews and screenshots. */
@Composable
fun QuickShareContent(
    state: QuickShareUiState,
    modifier: Modifier = Modifier,
    onCreate: () -> Unit = {},
    onClose: () -> Unit = {},
    onCopyLink: (String) -> Unit = {},
    onShareLink: (String) -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
            .testTag(QUICK_SHARE_TAG),
    ) {
        Text(
            stringResource(R.string.albums_quick_share_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
        )
        when (state.status) {
            QuickShareUiState.Status.LOADING -> Box(
                Modifier.fillMaxWidth().padding(32.dp),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            QuickShareUiState.Status.READY -> Ready(state, onCreate, onClose)

            QuickShareUiState.Status.WORKING -> Working(state)

            QuickShareUiState.Status.DONE -> Done(state, onClose, onCopyLink, onShareLink)
        }
    }
}

@Composable
private fun Ready(state: QuickShareUiState, onCreate: () -> Unit, onClose: () -> Unit) {
    val possible = state.availability == PublicLinkAvailability.AVAILABLE && state.own > 0
    ReadyMessage(state)
    if (possible) ReadyProblem(state)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
    ) {
        TextButton(onClick = onClose) { Text(stringResource(R.string.albums_cancel)) }
        if (possible) {
            Button(onClick = onCreate, enabled = state.canCreate) {
                Text(stringResource(R.string.albums_quick_share_create))
            }
        }
    }
}

/** What will be made, or why no link can be made. */
@Composable
private fun ReadyMessage(state: QuickShareUiState) {
    when {
        state.availability != PublicLinkAvailability.AVAILABLE -> Body(state.availability.reason())

        state.own == 0 -> Body(stringResource(R.string.albums_quick_share_none_own))

        else -> {
            Body(pluralStringResource(R.plurals.albums_quick_share_message, state.own, state.title, state.own))
            Note(stringResource(R.string.albums_share_link_note))
        }
    }
    if (state.notOwn > 0 && state.own > 0) {
        Note(pluralStringResource(R.plurals.albums_quick_share_not_own, state.notOwn, state.notOwn))
    }
}

/** Offline, or the last try failed. */
@Composable
private fun ReadyProblem(state: QuickShareUiState) {
    val problem = when {
        !state.online || state.failure == QuickShareUiState.Failure.OFFLINE -> R.string.albums_quick_share_offline
        state.failure == QuickShareUiState.Failure.REFUSED -> R.string.albums_quick_share_failed
        else -> return
    }
    Text(
        stringResource(problem),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
    )
}

@Composable
private fun Working(state: QuickShareUiState) {
    Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val copied = state.done >= state.own
        Text(
            if (copied) {
                stringResource(R.string.albums_quick_share_linking)
            } else {
                stringResource(R.string.albums_quick_share_adding, state.done, state.own)
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        if (copied || state.own == 0) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(progress = { state.done.toFloat() / state.own }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Done(
    state: QuickShareUiState,
    onClose: () -> Unit,
    onCopyLink: (String) -> Unit,
    onShareLink: (String) -> Unit,
) {
    Body(
        pluralStringResource(
            R.plurals.albums_quick_share_done,
            state.own,
            state.albumName.orEmpty(),
            state.own,
        ),
    )
    state.link?.let { LinkDetails(it, state.unencrypted, onCopyLink, onShareLink) }
    if (state.notOwn > 0) Note(pluralStringResource(R.plurals.albums_quick_share_not_own, state.notOwn, state.notOwn))
    Note(stringResource(R.string.albums_quick_share_manage))
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onClose) { Text(stringResource(R.string.albums_quick_share_close)) }
    }
}

@Composable
private fun Body(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
    )
}

/** The sheet's column, for tests. */
const val QUICK_SHARE_TAG = "quickShare"
