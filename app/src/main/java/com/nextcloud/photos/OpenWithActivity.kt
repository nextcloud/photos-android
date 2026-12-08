/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.ui.layout.ContentScale
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nextcloud.photos.core.data.applock.AppLock
import com.nextcloud.photos.feature.upload.UploadEvents
import com.nextcloud.photos.feature.upload.UploadSheet
import com.nextcloud.photos.feature.upload.UploadViewModel
import com.nextcloud.photos.feature.upload.sheetActions
import com.nextcloud.photos.feature.viewer.LocalFile
import com.nextcloud.photos.feature.viewer.LocalFileScreen
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * "Open with" from other apps (SPEC §7.24): `ACTION_VIEW` of an image or video opens it in a viewer for the local file,
 * from where it can be uploaded to Nextcloud.
 */
@AndroidEntryPoint
class OpenWithActivity : ComponentActivity() {

    @Inject
    lateinit var appLock: AppLock

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val file = localFile(intent)
        if (file == null) {
            Toast.makeText(this, R.string.open_with_unsupported, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        setContent {
            ActivityTheme(window, appLock) {
                val uploads: UploadViewModel = hiltViewModel()
                val state by uploads.state.collectAsStateWithLifecycle()
                UploadEvents(uploads)
                LocalFileScreen(
                    file = file,
                    image = { modifier ->
                        AsyncImage(
                            model = file.uri,
                            contentDescription = file.name,
                            contentScale = ContentScale.Fit,
                            modifier = modifier,
                        )
                    },
                    onClose = ::finish,
                    // Copied into the app first: the read permission ends with this screen.
                    onUpload = { uploads.open(listOf(file.uri), listOf(file.mimeType), copy = true) },
                )
                state.sheet?.let { UploadSheet(it, sheetActions(uploads)) }
            }
        }
    }

    /** The image or video to show; null for anything else (other types, `file://` URIs). */
    private fun localFile(intent: Intent): LocalFile? {
        val uri = intent.data?.takeIf {
            intent.action == Intent.ACTION_VIEW && it.scheme == ContentResolver.SCHEME_CONTENT
        } ?: return null
        val mimeType = (runCatching { contentResolver.getType(uri) }.getOrNull() ?: intent.type)
            ?.takeIf { it.startsWith("image/") || it.startsWith("video/") }
            ?: return null
        return LocalFile(uri.toString(), displayName(uri), mimeType)
    }

    private fun displayName(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
}
