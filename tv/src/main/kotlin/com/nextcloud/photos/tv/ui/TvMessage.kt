/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text

/**
 * A full-screen message on the TV: a title, a text and up to two buttons; the first button has the focus. Used for
 * questions (http://, certificates, log out), progress and empty states.
 */
@Composable
fun TvMessage(
    title: String,
    text: String? = null,
    primary: Pair<String, () -> Unit>? = null,
    secondary: Pair<String, () -> Unit>? = null,
) {
    val focus = remember { FocusRequester() }
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = MAX_WIDTH.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            text?.let { Text(it, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center) }
            if (primary != null || secondary != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    primary?.let { (label, onClick) ->
                        Button(onClick = onClick, modifier = Modifier.focusRequester(focus)) { Text(label) }
                    }
                    secondary?.let { (label, onClick) -> OutlinedButton(onClick = onClick) { Text(label) } }
                }
            }
        }
    }
    if (primary != null) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

private const val MAX_WIDTH = 720
