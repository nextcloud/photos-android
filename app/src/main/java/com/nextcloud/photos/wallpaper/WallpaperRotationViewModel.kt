/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wallpaper

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.wallpaper.WallpaperRotationConfig
import com.nextcloud.photos.core.data.wallpaper.WallpaperRotationScheduler
import com.nextcloud.photos.core.data.wallpaper.WallpaperRotationStore
import com.nextcloud.photos.core.data.wallpaper.WallpaperTarget
import com.nextcloud.photos.core.ui.WallpaperRotationControl
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The app's [WallpaperRotationControl] (SPEC §7.22). */
@HiltViewModel
class WallpaperRotationViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val store: WallpaperRotationStore,
    private val scheduler: WallpaperRotationScheduler,
) : ViewModel(),
    WallpaperRotationControl {
    override val config: Flow<WallpaperRotationConfig?> = store.config

    override fun start(albumId: Long, albumName: String, target: WallpaperTarget) {
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            store.start(account.id, albumId, albumName, target)
            scheduler.changed()
        }
    }

    override fun stop() {
        viewModelScope.launch {
            store.stop()
            scheduler.changed()
        }
    }
}
