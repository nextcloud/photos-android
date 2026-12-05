/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.designsystem.ColorSource
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.ColorMode
import com.nextcloud.photos.core.model.ThemeMode
import com.nextcloud.photos.feature.upload.ShareUploadScreen
import dagger.hilt.android.AndroidEntryPoint

/**
 * "Nextcloud Photos" in the share sheet of other apps (SPEC §7.17, §7.24): images and videos are uploaded to the
 * chosen account and folder. A translucent activity, so the upload sheet shows over the app that shares.
 */
@AndroidEntryPoint
class ShareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val uris = sharedUris(intent)
        val mimeTypes = uris.map { contentResolver.getType(it) ?: intent.type }
        setContent {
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
            ) {
                ShareUploadScreen(
                    uris = uris.map(Uri::toString),
                    mimeTypes = mimeTypes,
                    onDone = ::finish,
                )
            }
        }
    }

    private fun sharedUris(intent: Intent): List<Uri> = when (intent.action) {
        Intent.ACTION_SEND -> listOfNotNull(
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java),
        )

        Intent.ACTION_SEND_MULTIPLE ->
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()

        else -> emptyList()
    }.filter { it.scheme == "content" }
}
