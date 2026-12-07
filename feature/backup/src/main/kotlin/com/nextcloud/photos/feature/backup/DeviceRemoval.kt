/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.backup

import android.Manifest
import android.app.Activity
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.nextcloud.photos.core.backup.DeviceMediaRemover
import com.nextcloud.photos.core.backup.DirectDeletion
import com.nextcloud.photos.core.logging.PhotosLog

/**
 * Removes device files with the system's confirmation (SPEC §7.18.8) and calls [onFinished] when it is over, whatever
 * the user answered; the caller then looks in MediaStore for what is gone. Android 11+: the system's trash requests,
 * one after the other until one is declined. Android 10: each file directly, asking the user where the system wants it.
 * Android 9 and older: `WRITE_EXTERNAL_STORAGE`, then directly.
 *
 * @return starts the removal of the given content URIs
 */
@Composable
fun rememberDeviceRemoval(remover: DeviceMediaRemover, onFinished: () -> Unit): (List<Uri>) -> Unit {
    val finished = rememberUpdatedState(onFinished)
    val run = remember(remover) { RemovalRun(remover) { finished.value() } }
    val system = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult(), run::answered)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), run::permitted)
    run.ask = { system.launch(IntentSenderRequest.Builder(it).build()) }
    run.askPermission = { permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
    return run::start
}

/** One removal: what is left to remove or ask for. */
private class RemovalRun(private val remover: DeviceMediaRemover, private val onFinished: () -> Unit) {
    var ask: (IntentSender) -> Unit = {}
    var askPermission: () -> Unit = {}
    private val requests = ArrayDeque<IntentSender>()
    private val direct = ArrayDeque<Uri>()

    /** The file of Android 10 the user is asked about. */
    private var asked: Uri? = null

    fun start(uris: List<Uri>) {
        requests.clear()
        direct.clear()
        asked = null
        if (uris.isEmpty()) return onFinished()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val made = runCatching { remover.trashRequests(uris) }
                .onFailure { PhotosLog.w(TAG, "System request not made", it) }
                .getOrNull() ?: return onFinished()
            requests.addAll(made)
            next()
        } else {
            direct.addAll(uris)
            if (remover.needsWritePermission) askPermission() else next()
        }
    }

    fun answered(result: ActivityResult) {
        if (result.resultCode != Activity.RESULT_OK) {
            // Declined: nothing more is asked.
            requests.clear()
            direct.clear()
            asked = null
            return onFinished()
        }
        // Android 10: allowed for this file, which is deleted now.
        asked?.let { uri ->
            asked = null
            if (remover.delete(uri) != DirectDeletion.Deleted) PhotosLog.w(TAG, "Allowed file not deleted")
        }
        next()
    }

    fun permitted(granted: Boolean) {
        if (granted) {
            next()
        } else {
            direct.clear()
            onFinished()
        }
    }

    private fun next() {
        requests.removeFirstOrNull()?.let { return ask(it) }
        while (true) {
            val uri = direct.removeFirstOrNull() ?: return onFinished()
            when (val deletion = remover.delete(uri)) {
                is DirectDeletion.Ask -> {
                    asked = uri
                    return ask(deletion.request)
                }

                DirectDeletion.Deleted, DirectDeletion.Failed -> Unit
            }
        }
    }

    private companion object {
        const val TAG = "DeviceRemoval"
    }
}
