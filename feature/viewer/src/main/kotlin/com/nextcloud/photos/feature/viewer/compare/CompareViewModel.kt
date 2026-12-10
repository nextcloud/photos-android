/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.compare

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.domain.compare.CompareLayout
import com.nextcloud.photos.core.model.MediaItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The photos of the compare view, in the order they were chosen; null while they are read. */
@HiltViewModel
class CompareViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val library: LibraryRepository,
) : ViewModel() {
    private val _items = MutableStateFlow<List<MediaItem>?>(null)
    val items: StateFlow<List<MediaItem>?> = _items.asStateFlow()
    private var loaded: List<Long>? = null

    /** Reads [fileIds] (at most four, SPEC §7.8) from the index, once per set of ids. */
    fun load(fileIds: List<Long>) {
        if (fileIds == loaded) return
        loaded = fileIds
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val ids = fileIds.take(CompareLayout.MAX_PHOTOS)
            val byId = library.items(account.id, ids).associateBy { it.fileId }
            _items.value = ids.mapNotNull { byId[it] }
        }
    }
}
