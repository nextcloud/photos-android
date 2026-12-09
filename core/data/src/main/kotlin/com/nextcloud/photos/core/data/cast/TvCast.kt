/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.cast

import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Chromecast for the viewer and the memory slideshow (SPEC §7.2, §7.12, "Continue on TV" §8): the photo or video
 * shown on the phone is shown on the TV, and paging follows. Photos go as a TV-sized preview, videos as the file,
 * both through the phone's own server ([CastPublisher]), which stops when the session ends. Without Cast
 * ([NoCastRoute], the generic flavor) the state stays [CastState.Unsupported] and nothing happens.
 */
@Singleton
class TvCast internal constructor(
    private val route: CastRoute,
    private val publisher: CastPublisher,
    private val sources: CastSources,
    scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) {
    @Inject constructor(route: CastRoute, publisher: CastPublisher, sources: CastSources) :
        this(route, publisher, sources, CoroutineScope(SupervisorJob() + Dispatchers.Default), Dispatchers.IO)

    val state: StateFlow<CastState> = route.state

    /** What the TV shows (or is being sent), so that the same photo isn't sent again. */
    private data class Shown(val session: String, val accountId: AccountId, val fileId: Long, val etag: String)

    private val lock = Any()
    private var shown: Shown? = null

    init {
        // A session that ends takes the phone's server down with it.
        scope.launch {
            route.state.collect { state ->
                if (state !is CastState.Connected) {
                    synchronized(lock) { shown = null }
                    publisher.stop()
                }
            }
        }
    }

    /** Looks for devices while a Cast button is on screen. */
    fun startDiscovery(): AutoCloseable = route.startDiscovery()

    fun connect(device: CastDevice) = route.connect(device.id)

    fun disconnect() = route.disconnect()

    /**
     * Shows [item] on the TV while a session is connected; nothing when it already shows it (the same version).
     * Returns whether it was sent. Called on the main thread.
     */
    suspend fun show(account: Account, item: MediaItem): Boolean {
        val connected = route.state.value as? CastState.Connected ?: return false
        val key = Shown(connected.session, account.id, item.fileId, item.etag)
        synchronized(lock) {
            if (shown == key) return false
            shown = key
        }
        var sent = false
        try {
            val source = sources.source(account, item)
            val device = route.deviceAddress()
            val url = withContext(io) { publisher.publish(source, device) }
            // Not when the user paged on meanwhile, or the phone has no address in the TV's network.
            if (url != null && synchronized(lock) { shown == key }) {
                route.show(CastMedia(url, mimeType(item), item.name, video = item.kind == MediaKind.VIDEO))
                sent = true
            }
        } finally {
            // Failed or cancelled: the next call sends it again.
            if (!sent) forget(key)
        }
        return sent
    }

    private fun forget(key: Shown) = synchronized(lock) { if (shown == key) shown = null }

    private fun mimeType(item: MediaItem): String = when {
        // The receiver chooses its player by type: QuickTime files are MP4 for it.
        item.kind == MediaKind.VIDEO && item.mimeType == QUICKTIME -> MP4

        item.kind == MediaKind.VIDEO -> item.mimeType

        // Previews are JPEG.
        else -> JPEG
    }

    private companion object {
        const val QUICKTIME = "video/quicktime"
        const val MP4 = "video/mp4"
        const val JPEG = "image/jpeg"
    }
}
