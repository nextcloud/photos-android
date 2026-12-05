/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.connectivity.NetworkMonitor
import com.nextcloud.photos.core.data.media.Originals
import com.nextcloud.photos.core.data.offline.OfflineAlbum
import com.nextcloud.photos.core.data.offline.OfflineProgress
import com.nextcloud.photos.core.data.offline.OfflineStore
import com.nextcloud.photos.core.data.offline.OfflineSync
import com.nextcloud.photos.core.data.offline.OfflineUsage
import com.nextcloud.photos.core.data.settings.SettingsRepository
import com.nextcloud.photos.core.data.storage.PreviewCache
import com.nextcloud.photos.core.model.AppSettings
import com.nextcloud.photos.core.model.OfflineQuality
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the offline files are doing (Settings › Storage, SPEC §7.19). */
sealed interface OfflineStatus {
    data object UpToDate : OfflineStatus

    data class Downloading(val done: Int, val total: Int) : OfflineStatus

    /** Files wait for a network that is not metered ("Download only on Wi-Fi"). */
    data class WaitingForWifi(val count: Int) : OfflineStatus

    /** Files wait for the next pass (no connection, or it is about to start). */
    data class Waiting(val count: Int) : OfflineStatus
}

data class StorageUiState(
    /** Null while measuring. */
    val previewBytes: Long? = null,
    val previewLimit: Long = AppSettings.DEFAULT_PREVIEW_CACHE_LIMIT,
    val originalsBytes: Long? = null,
    val offline: OfflineUsage = OfflineUsage(),
    /** Albums made available offline (AL-8). */
    val albums: List<OfflineAlbum> = emptyList(),
    val progress: OfflineProgress? = null,
    val quality: OfflineQuality = OfflineQuality.ORIGINALS,
    val wifiOnly: Boolean = true,
    val metered: Boolean = false,
    val clearing: Boolean = false,
) {
    val status: OfflineStatus
        get() = when {
            progress != null -> OfflineStatus.Downloading(progress.done, progress.total)
            offline.pending == 0 -> OfflineStatus.UpToDate
            wifiOnly && metered -> OfflineStatus.WaitingForWifi(offline.pending)
            else -> OfflineStatus.Waiting(offline.pending)
        }
}

private data class CacheSizes(val previews: Long? = null, val originals: Long? = null, val clearing: Boolean = false)

/**
 * Settings › Storage (SPEC §7.19, §5.4): the preview cache with its limit, the originals cache, the offline files of
 * the current account and their settings, "Clear cache" and "Remove all offline files".
 */
@HiltViewModel
class StorageViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val settings: SettingsRepository,
    private val offline: OfflineStore,
    sync: OfflineSync,
    private val originals: Originals,
    private val previews: PreviewCache,
    network: NetworkMonitor,
) : ViewModel() {

    private val sizes = MutableStateFlow(CacheSizes())

    private val usage = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) {
            flowOf(OfflineUsage() to emptyList())
        } else {
            combine(offline.usage(account.id), offline.albums(account.id)) { usage, albums -> usage to albums }
        }
    }

    private val progress = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) flowOf(null) else sync.progress(account.id)
    }

    val state: StateFlow<StorageUiState> =
        combine(sizes, settings.settings, usage, progress, network.metered) {
                sizes,
                settings,
                usage,
                progress,
                metered,
            ->
            StorageUiState(
                previewBytes = sizes.previews,
                previewLimit = settings.previewCacheLimit,
                originalsBytes = sizes.originals,
                offline = usage.first,
                albums = usage.second,
                progress = progress,
                quality = settings.offlineQuality,
                wifiOnly = settings.offlineWifiOnly,
                metered = metered,
                clearing = sizes.clearing,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), StorageUiState())

    init {
        measure()
    }

    fun setPreviewLimit(bytes: Long) {
        viewModelScope.launch {
            settings.setPreviewCacheLimit(bytes)
            measure()
        }
    }

    fun setQuality(quality: OfflineQuality) {
        viewModelScope.launch { settings.setOfflineQuality(quality) }
    }

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch { settings.setOfflineWifiOnly(enabled) }
    }

    /** Previews and cached originals of every account; offline files stay. */
    fun clearCache() {
        if (sizes.value.clearing) return
        sizes.update { it.copy(clearing = true) }
        viewModelScope.launch {
            previews.clear()
            accounts.accounts.first().forEach { originals.clear(it.id) }
            sizes.update { it.copy(clearing = false) }
            measure()
        }
    }

    /** "Remove all offline files" of the current account. */
    fun removeAllOffline() {
        viewModelScope.launch { accounts.currentAccount.first()?.let { offline.removeAll(it.id) } }
    }

    private fun measure() {
        viewModelScope.launch {
            val account = accounts.currentAccount.first()
            val previewBytes = previews.bytes()
            val originalBytes = account?.let { originals.cacheBytes(it.id) } ?: 0L
            sizes.update { it.copy(previews = previewBytes, originals = originalBytes) }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
