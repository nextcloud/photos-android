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
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.IntentCompat
import com.nextcloud.photos.core.data.applock.AppLock
import com.nextcloud.photos.feature.upload.ShareUploadScreen
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * "Nextcloud Photos" in the share sheet of other apps (SPEC §7.17, §7.24): images and videos are uploaded to the
 * chosen account and folder. A translucent activity, so the upload sheet shows over the app that shares.
 */
@AndroidEntryPoint
class ShareActivity : ComponentActivity() {

    @Inject
    lateinit var appLock: AppLock

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val uris = sharedUris(intent)
        val mimeTypes = uris.map { contentResolver.getType(it) ?: intent.type }
        setContent {
            ActivityTheme(window, appLock) {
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
