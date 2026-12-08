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
import com.nextcloud.photos.core.data.applock.AppLock
import com.nextcloud.photos.core.designsystem.ColorSource
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.ColorMode
import com.nextcloud.photos.core.model.ThemeMode
import com.nextcloud.photos.core.ui.AppLockGate

/**
 * The theme of the app's side activities (share target, "Open with"): the user's theme and colour settings, no
 * screenshots when the managed configuration forbids them, and app lock (SPEC §7.25).
 */
@Composable
internal fun ActivityTheme(window: Window, appLock: AppLock, content: @Composable () -> Unit) {
    val appViewModel: AppViewModel = hiltViewModel()
    val settings by appViewModel.settings.collectAsStateWithLifecycle()
    val managed by appViewModel.managedConfiguration.collectAsStateWithLifecycle()
    SecureWindow(window, managed.disableScreenshots, appLock)
    PhotosTheme(
        darkTheme = when (settings.theme) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        },
        colorSource = if (settings.colors == ColorMode.DEVICE) ColorSource.DYNAMIC else ColorSource.SERVER,
    ) {
        AppLockGate(appLock, content = content)
    }
}

/**
 * FLAG_SECURE: no screenshots when the managed configuration forbids them (SPEC §5.1), and no picture in the recent
 * apps while app lock is on with "Hide in recent apps" (SPEC §7.25).
 */
@Composable
internal fun SecureWindow(window: Window, disableScreenshots: Boolean, appLock: AppLock) {
    val hideInRecents by appLock.hideInRecents.collectAsStateWithLifecycle(initialValue = false)
    LaunchedEffect(disableScreenshots, hideInRecents) {
        if (disableScreenshots || hideInRecents) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}
