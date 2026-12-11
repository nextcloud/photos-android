/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nextcloud.photos.core.data.wallpaper.WallpaperRotationConfig
import com.nextcloud.photos.core.data.wallpaper.WallpaperTarget
import kotlinx.coroutines.flow.Flow

/**
 * The daily wallpaper from an album (SPEC §7.22): started from an album's menu, stopped there or in Settings. The app
 * provides it ([LocalWallpaperRotation]); where it does not (TV, previews), the entries are not offered.
 */
interface WallpaperRotationControl {
    val config: Flow<WallpaperRotationConfig?>

    /** Sets a photo of [albumId] as the wallpaper of [target] now, and another every day. */
    fun start(albumId: Long, albumName: String, target: WallpaperTarget)

    /** Stops changing the wallpaper; the one set stays. */
    fun stop()
}

val LocalWallpaperRotation = staticCompositionLocalOf<WallpaperRotationControl?> { null }

/** "Change wallpaper daily": where the album's photos go (home screen, lock screen or both). */
@Composable
fun WallpaperRotationDialog(albumName: String, onStart: (WallpaperTarget) -> Unit, onDismiss: () -> Unit) {
    var target by rememberSaveable { mutableStateOf(WallpaperTarget.BOTH) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wallpaper_rotation_title)) },
        text = {
            Column {
                Text(stringResource(R.string.wallpaper_rotation_message, albumName))
                Column(Modifier.selectableGroup().padding(top = 8.dp)) {
                    WallpaperTarget.entries.forEach { option ->
                        Row(
                            Modifier.fillMaxWidth()
                                .selectable(option == target, role = Role.RadioButton) { target = option }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = option == target, onClick = null)
                            Text(
                                stringResource(option.label()),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onStart(target) }) { Text(stringResource(R.string.wallpaper_rotation_start)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.wallpaper_rotation_cancel)) }
        },
    )
}

fun WallpaperTarget.label(): Int = when (this) {
    WallpaperTarget.HOME -> R.string.wallpaper_rotation_home
    WallpaperTarget.LOCK -> R.string.wallpaper_rotation_lock
    WallpaperTarget.BOTH -> R.string.wallpaper_rotation_both
}
