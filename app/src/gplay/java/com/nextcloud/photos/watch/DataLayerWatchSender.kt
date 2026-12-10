/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.watch

import android.content.Context
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.WatchDigest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The digest as one data item ([WatchDigest.PATH]) with its photos as assets: the Data Layer keeps it until the watch
 * connects, gives it to a watch paired later or whose app was re-installed, and transfers an asset the watch already
 * has only once. Photos no longer in the digest go with the item's next version.
 */
class DataLayerWatchSender @Inject constructor(@param:ApplicationContext private val context: Context) : WatchSender {
    override suspend fun hasWatch(): Boolean = try {
        Wearable.getCapabilityClient(context)
            .getCapability(WatchDigest.CAPABILITY, CapabilityClient.FILTER_ALL)
            .await()
            .nodes
            .isNotEmpty()
    } catch (e: ApiException) {
        // No Play Services or no Wear OS app on this phone.
        PhotosLog.d(TAG, "No watch: ${e.statusCode}")
        false
    }

    override suspend fun send(watchPackage: WatchPackage) {
        check(watchPackage.isConsistent()) { "Digest and photos differ" }
        val request = PutDataMapRequest.create(WatchDigest.PATH).apply {
            dataMap.putString(WatchDigest.DIGEST_KEY, watchPackage.digest.encode())
            watchPackage.files.forEach { (name, jpeg) ->
                dataMap.putAsset(WatchDigest.ASSET_PREFIX + name, Asset.createFromBytes(jpeg))
            }
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(context).putDataItem(request).await()
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { continuation.resume(it) }
        addOnFailureListener { continuation.resumeWithException(it) }
        addOnCanceledListener { continuation.cancel() }
    }

    private companion object {
        const val TAG = "Watch"
    }
}
