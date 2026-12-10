/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wear

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.nextcloud.photos.core.model.WatchDigest
import com.nextcloud.photos.wear.complication.PhotoComplicationService
import com.nextcloud.photos.wear.tile.PhotoTileService

/**
 * Takes the phone's digest out of the Data Layer into the [DigestStore] (SPEC §10). Blocking: not on the main thread.
 */
class DigestSync(private val context: Context, private val store: DigestStore = DigestStore.get(context)) {
    /** A data item of the phone app's digest arrived or changed. */
    fun receive(item: DataItem) {
        val map = DataMapItem.fromDataItem(item).dataMap
        val digest = map.getString(WatchDigest.DIGEST_KEY)?.let(WatchDigest::decode) ?: return
        val client = Wearable.getDataClient(context)
        store.save(digest) { name ->
            map.getAsset(WatchDigest.ASSET_PREFIX + name)?.let { asset ->
                runCatching { Tasks.await(client.getFdForAsset(asset)).inputStream }
                    .onFailure { Log.w(TAG, "Photo not received", it) }
                    .getOrNull()
            }
        }
        refreshSurfaces(context)
    }

    /** Reads the current digest (a re-installed app, or a change missed while the app was stopped). */
    fun pull() {
        val uri = Uri.Builder().scheme(PutDataRequest.WEAR_URI_SCHEME).path(WatchDigest.PATH).build()
        val items = Tasks.await(Wearable.getDataClient(context).getDataItems(uri))
        try {
            items.firstOrNull()?.let(::receive)
        } finally {
            items.release()
        }
    }

    companion object {
        private const val TAG = "WatchDigest"

        /** The tile and the complication show the new photo of the day. */
        fun refreshSurfaces(context: Context) {
            TileService.getUpdater(context).requestUpdate(PhotoTileService::class.java)
            ComplicationDataSourceUpdateRequester
                .create(context, ComponentName(context, PhotoComplicationService::class.java))
                .requestUpdateAll()
        }
    }
}

/** Data Layer events from the phone app. */
class DigestListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val sync = DigestSync(this)
        events.filter { it.dataItem.uri.path == WatchDigest.PATH }.forEach { event ->
            when (event.type) {
                DataEvent.TYPE_CHANGED -> sync.receive(event.dataItem)

                DataEvent.TYPE_DELETED -> {
                    DigestStore.get(this).clear()
                    DigestSync.refreshSurfaces(this)
                }
            }
        }
    }
}
