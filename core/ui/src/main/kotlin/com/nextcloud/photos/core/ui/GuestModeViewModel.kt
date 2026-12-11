/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CoPresent
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.guest.GuestModeStore
import com.nextcloud.photos.core.data.guest.GuestShow
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.memories.MemoriesRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.ui.memories.MemoryText
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Clock
import java.util.Locale
import javax.inject.Inject

/** "Show to a guest…" (SPEC §8, as iOS §16.8.3): reads what the guest may see, explains Guest Mode and starts it. */
@HiltViewModel
class GuestModeViewModel @Inject constructor(
    @param:ApplicationContext private val context: android.content.Context,
    private val accounts: AccountRepository,
    private val albums: AlbumRepository,
    private val library: LibraryRepository,
    private val memories: MemoriesRepository,
    private val store: GuestModeStore,
    private val clock: Clock,
) : ViewModel() {
    private val pendingShow = MutableStateFlow<GuestShow?>(null)

    /** The show waiting for "Start Guest Mode". */
    val pending: StateFlow<GuestShow?> = pendingShow.asStateFlow()

    /** An album's photos as they are now. */
    fun prepareAlbum(albumId: Long) {
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val album = albums.album(account.id, albumId).first() ?: return@launch
            val items = library.albumTimeline(account.id, albumId).first().map { it.fileId }
            pendingShow.value = GuestShow(
                account = account.id.value,
                kind = GuestShow.Kind.ALBUM,
                title = album.name,
                items = items,
                startedAt = clock.millis(),
            ).takeIf { items.isNotEmpty() }
        }
    }

    /** A memory's photos, with its title and dates. */
    fun prepareMemory(memoryId: String) {
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val memory = memories.memory(account.id, memoryId).first() ?: return@launch
            val locale = Locale.getDefault()
            pendingShow.value = GuestShow(
                account = account.id.value,
                kind = GuestShow.Kind.MEMORY,
                title = MemoryText.title(context.resources, memory, locale),
                subtitle = MemoryText.dateLine(context.resources, memory, locale),
                items = memory.items,
                startedAt = clock.millis(),
            ).takeIf { memory.items.isNotEmpty() }
        }
    }

    fun cancel() {
        pendingShow.value = null
    }

    fun start() {
        val show = pendingShow.value ?: return
        pendingShow.value = null
        viewModelScope.launch { store.start(show) }
    }
}

/** Keeps a guest in the app with screen pinning; the system asks the user to confirm it. */
fun Activity.pinForGuest() {
    runCatching { startLockTask() }.onFailure { PhotosLog.w("GuestMode", "Screen pinning not started", it) }
}

/** Explains what a guest can and cannot do and starts Guest Mode (as iOS `GuestStartSheet`). */
@Composable
fun GuestModeStartDialog(viewModel: GuestModeViewModel = hiltViewModel()) {
    val show by viewModel.pending.collectAsStateWithLifecycle()
    val current = show ?: return
    val activity = LocalActivity.current
    val protected = LocalDeviceAuthenticator.current.isAvailable(LocalContext.current)
    AlertDialog(
        onDismissRequest = viewModel::cancel,
        icon = { Icon(Icons.Outlined.CoPresent, contentDescription = null) },
        title = { Text(stringResource(R.string.guest_start_title, current.title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.guest_explanation))
                if (!protected) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Text(stringResource(R.string.guest_unprotected), color = MaterialTheme.colorScheme.error)
                    }
                }
                Text(stringResource(R.string.guest_pinning_tip), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                viewModel.start()
                activity?.pinForGuest()
            }) { Text(stringResource(R.string.guest_start)) }
        },
        dismissButton = { TextButton(onClick = viewModel::cancel) { Text(stringResource(R.string.guest_cancel)) } },
    )
}
