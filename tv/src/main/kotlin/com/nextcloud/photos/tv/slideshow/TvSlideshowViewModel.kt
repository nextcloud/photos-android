/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.slideshow

import androidx.lifecycle.ViewModel
import com.nextcloud.photos.core.model.Account
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** The slideshows' settings and the family slideshow (SPEC §9). */
@HiltViewModel
class TvSlideshowViewModel @Inject constructor(
    private val store: TvSettingsStore,
    private val playlists: TvPlaylists,
) : ViewModel() {
    val settings: StateFlow<TvSlideshowSettings> = store.settings

    suspend fun family(account: Account, albumId: Long): TvSlideshowSource? = playlists.family(account, albumId)

    /** The family slideshow goes on here after a restart. */
    fun saveStep(step: Long) {
        store.familyPosition = step
    }
}
