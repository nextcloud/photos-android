/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.postcard

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.domain.extras.PostcardStyle
import com.nextcloud.photos.feature.viewer.R
import com.nextcloud.photos.feature.viewer.film.FilmPictures
import kotlinx.coroutines.launch

/** "Send as postcard…" for the photo [fileId] (SPEC §8, as iOS §16.7.1). */
@Composable
fun PostcardRoute(
    fileId: Long,
    pictures: FilmPictures,
    onClose: () -> Unit,
    viewModel: PostcardViewModel = hiltViewModel(),
) {
    LaunchedEffect(fileId) { viewModel.load(fileId, pictures) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val subject = stringResource(R.string.postcard_share_subject)
    val shareTitle = stringResource(R.string.postcard_share)
    PostcardScreen(
        state = state,
        actions = PostcardActions(
            onClose = onClose,
            onStyle = viewModel::setStyle,
            onGreeting = viewModel::setGreeting,
            onMessage = viewModel::setMessage,
            onRecipient = viewModel::setRecipient,
            onTurn = viewModel::turn,
            onSend = viewModel::send,
            onCopyLink = {
                state.sent?.link?.let { link ->
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(link, link))) }
                }
            },
            onShare = {
                val uris = ArrayList(viewModel.shareUris())
                val send = Intent(Intent.ACTION_SEND_MULTIPLE)
                    .setType("image/jpeg")
                    .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    .putExtra(Intent.EXTRA_SUBJECT, subject)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                state.sent?.link?.let { send.putExtra(Intent.EXTRA_TEXT, it) }
                runCatching { context.startActivity(Intent.createChooser(send, shareTitle)) }
            },
        ),
    )
}

/** The card (a tap turns it over), its style and texts, and Send; once sent, the link and Share. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostcardScreen(state: PostcardUiState, actions: PostcardActions, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.postcard_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onClose) {
                        Icon(Icons.Default.Close, stringResource(R.string.postcard_close))
                    }
                },
                actions = {
                    when {
                        state.sending -> CircularProgressIndicator(
                            Modifier.padding(12.dp).size(24.dp),
                            strokeWidth = 2.dp,
                        )

                        state.sent == null -> TextButton(onClick = actions.onSend, enabled = state.photo != null) {
                            Text(stringResource(R.string.postcard_send))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(state, actions)
            if (state.failed) {
                Text(stringResource(R.string.postcard_failed), color = MaterialTheme.colorScheme.error)
            }
            val sent = state.sent
            if (sent != null) {
                Text(
                    sent.link ?: stringResource(R.string.postcard_no_link, sent.folder),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (sent.link != null) {
                        OutlinedButton(onClick = actions.onCopyLink) {
                            Text(stringResource(R.string.postcard_copy_link))
                        }
                    }
                    Button(onClick = actions.onShare) { Text(stringResource(R.string.postcard_share)) }
                }
            } else {
                Editor(state, actions)
            }
        }
    }
}

@Composable
private fun Card(state: PostcardUiState, actions: PostcardActions) {
    val layout = state.layout
    val turnDescription = stringResource(R.string.postcard_turn)
    val side = state.preview
    Box(
        Modifier.fillMaxWidth()
            .aspectRatio((layout.width / layout.height).toFloat())
            .shadow(8.dp, RoundedCornerShape(4.dp))
            .clickable(onClick = actions.onTurn)
            .semantics {
                contentDescription = turnDescription
                customActions = listOf(
                    CustomAccessibilityAction(turnDescription) {
                        actions.onTurn()
                        true
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        side?.let { Image(it.asImageBitmap(), null, Modifier.matchParentSize()) }
            ?: CircularProgressIndicator()
        if (state.sent != null) {
            // The rubber stamp of a card that went out.
            Text(
                stringResource(R.string.postcard_sent),
                color = SENT_RED,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Black,
                modifier = Modifier.rotate(SENT_TURN)
                    .border(4.dp, SENT_RED, RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun Editor(state: PostcardUiState, actions: PostcardActions) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PostcardStyle.entries.forEach { style ->
            FilterChip(
                selected = state.content.style == style,
                onClick = { actions.onStyle(style) },
                label = { Text(stringResource(style.title()), maxLines = 1) },
            )
        }
    }
    OutlinedTextField(
        value = state.content.greeting,
        onValueChange = actions.onGreeting,
        label = { Text(stringResource(R.string.postcard_greeting_field)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = state.content.recipient,
        onValueChange = actions.onRecipient,
        label = { Text(stringResource(R.string.postcard_recipient_field)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = state.content.message,
        onValueChange = actions.onMessage,
        label = { Text(stringResource(R.string.postcard_message_field)) },
        minLines = 4,
        modifier = Modifier.fillMaxWidth(),
    )
}

private val SENT_RED = Color(0xFFC62828)
private const val SENT_TURN = -15f

private fun PostcardStyle.title() = when (this) {
    PostcardStyle.CLASSIC -> R.string.postcard_style_classic
    PostcardStyle.EDGE_TO_EDGE -> R.string.postcard_style_edge
    PostcardStyle.AIRMAIL -> R.string.postcard_style_airmail
    PostcardStyle.VINTAGE -> R.string.postcard_style_vintage
}
