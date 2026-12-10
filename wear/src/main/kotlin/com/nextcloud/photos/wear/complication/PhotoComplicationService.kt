/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wear.complication

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.nextcloud.photos.core.model.WatchDigest
import com.nextcloud.photos.wear.DigestStore
import com.nextcloud.photos.wear.WatchActivity
import com.nextcloud.photos.wear.WatchContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

/**
 * The "Photo of the day" complication (SPEC §10, as iOS's watch complication). Asked again when a digest arrives
 * ([com.nextcloud.photos.wear.DigestSync]) and every hour (the manifest's update period), so it follows the day.
 */
class PhotoComplicationService : SuspendingComplicationDataSourceService() {
    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData =
        withContext(Dispatchers.IO) {
            val store = DigestStore.get(this@PhotoComplicationService)
            store.reload()
            val content = WatchContent.of(store.digest.value, LocalDate.now(), ZoneId.systemDefault(), resources)
            val photo = (content as? WatchContent.Photo)?.let { icon(store, it.photo, request.complicationType) }
            PhotoComplications.data(this@PhotoComplicationService, request.complicationType, content, photo, tap())
        }

    override fun getPreviewData(type: ComplicationType): ComplicationData =
        PhotoComplications.data(this, type, WatchContent.Empty, null, null)

    private fun icon(store: DigestStore, photo: WatchDigest.Photo, type: ComplicationType): Icon? {
        val pixels = if (type == ComplicationType.PHOTO_IMAGE) LARGE_PIXELS else SMALL_PIXELS
        return store.bitmap(photo.file, pixels)?.let(Icon::createWithBitmap)
    }

    private fun tap(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, WatchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private companion object {
        /** Kept small: complication data crosses processes. */
        const val LARGE_PIXELS = 320
        const val SMALL_PIXELS = 120
    }
}
