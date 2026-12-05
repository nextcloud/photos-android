/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos

import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.ColorSource
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.ColorMode
import com.nextcloud.photos.core.model.ThemeMode

/**
 * The theme of the app's side activities (share target, "Open with"): the user's theme and colour settings, and no
 * screenshots when the managed configuration forbids them.
 */
@Composable
internal fun ActivityTheme(window: Window, content: @Composable () -> Unit) {
    val appViewModel: AppViewModel = hiltViewModel()
    val settings by appViewModel.settings.collectAsStateWithLifecycle()
    val managed by appViewModel.managedConfiguration.collectAsStateWithLifecycle()
    LaunchedEffect(managed.disableScreenshots) {
        if (managed.disableScreenshots) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    PhotosTheme(
        darkTheme = when (settings.theme) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        },
        colorSource = if (settings.colors == ColorMode.DEVICE) ColorSource.DYNAMIC else ColorSource.SERVER,
        content = content,
    )
}
