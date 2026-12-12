/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.albums

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.domain.sharing.PublicAlbumLink
import com.nextcloud.photos.core.domain.sharing.PublicAlbumLinks

/**
 * "Open public link" (SH-6, as iOS `OpenPublicLinkSheet`): a public album's link, typed or pasted, or the one a link
 * from outside brought ([initial], shown for the user to open). An http link is opened only after a warning.
 */
@Composable
fun OpenPublicLinkDialog(onOpen: (PublicAlbumLink) -> Unit, onDismiss: () -> Unit, initial: String = "") {
    var text by rememberSaveable { mutableStateOf(initial) }
    var unencrypted by rememberSaveable { mutableStateOf(false) }
    val link = PublicAlbumLinks.parse(text)
    val open = {
        if (link != null) {
            if (link.isUnencrypted) unencrypted = true else onOpen(link)
        }
    }
    if (unencrypted && link != null) {
        UnencryptedLinkDialog(link, onOpen = { onOpen(link) }, onDismiss = { unencrypted = false })
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.public_album_open_link)) },
        text = { OpenPublicLinkContent(text, onText = { text = it }, valid = link != null, onGo = open) },
        confirmButton = {
            TextButton(onClick = open, enabled = link != null) { Text(stringResource(R.string.public_album_open)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.public_album_cancel)) }
        },
    )
}

/** The dialog's field and note; also drawn alone in screenshot tests. */
@Composable
internal fun OpenPublicLinkContent(text: String, onText: (String) -> Unit, valid: Boolean, onGo: () -> Unit) {
    Column {
        OutlinedTextField(
            value = text,
            onValueChange = onText,
            label = { Text(stringResource(R.string.public_album_link)) },
            placeholder = { Text(stringResource(R.string.public_album_link_placeholder)) },
            singleLine = true,
            isError = text.isNotBlank() && !valid,
            supportingText = if (text.isNotBlank() && !valid) {
                { Text(stringResource(R.string.public_album_link_invalid)) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onGo() }),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.public_album_link_footer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun UnencryptedLinkDialog(link: PublicAlbumLink, onOpen: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.public_album_unencrypted_title)) },
        text = { Text(stringResource(R.string.public_album_unencrypted_message, link.host)) },
        confirmButton = {
            TextButton(onClick = onOpen) { Text(stringResource(R.string.public_album_open_anyway)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.public_album_cancel)) }
        },
    )
}
