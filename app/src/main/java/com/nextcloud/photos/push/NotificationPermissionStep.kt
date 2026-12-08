/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.push

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat

/**
 * Asks for the notification permission (Android 13+) once [due] (SPEC §7.21: after the backup step, not at first
 * launch); [onDone] gets the activity and whether notifications are allowed. On older versions, or when allowed
 * already, nothing is shown.
 */
@Composable
fun NotificationPermissionStep(due: Boolean, onDone: (activity: Activity?, allowed: Boolean) -> Unit) {
    val activity = LocalActivity.current
    val done by rememberUpdatedState(onDone)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        done(activity, granted)
    }
    // Asked once: a rotation while the system's question shows must not ask again.
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(due) {
        if (!due || asked) return@LaunchedEffect
        asked = true
        val needed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && activity != null &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needed) launcher.launch(Manifest.permission.POST_NOTIFICATIONS) else done(activity, true)
    }
}
