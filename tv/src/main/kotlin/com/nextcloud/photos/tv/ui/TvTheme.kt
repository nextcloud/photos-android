/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

/** Nextcloud blue on a dark room-friendly background; the address field is Material 3 (phones') and follows it. */
@Composable
fun TvTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(primary = NEXTCLOUD_BLUE, onPrimary = Color.White, background = BACKGROUND)
    androidx.compose.material3.MaterialTheme(
        colorScheme = androidx.compose.material3.darkColorScheme(primary = NEXTCLOUD_BLUE, background = BACKGROUND),
    ) {
        MaterialTheme(colorScheme = colors) {
            CompositionLocalProvider(
                LocalContentColor provides colors.onBackground,
                androidx.compose.material3.LocalContentColor provides colors.onBackground,
            ) {
                Box(Modifier.fillMaxSize().background(colors.background)) { content() }
            }
        }
    }
}

private val NEXTCLOUD_BLUE = Color(0xFF0082C9)
private val BACKGROUND = Color(0xFF101418)
