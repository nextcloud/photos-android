/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.insights

import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.tags.CullingRepository
import com.nextcloud.photos.core.database.library.InsightsCaptureRow
import com.nextcloud.photos.core.domain.insights.ExifFacts
import com.nextcloud.photos.core.domain.insights.InsightsRow
import com.nextcloud.photos.core.domain.insights.InsightsSummary
import com.nextcloud.photos.core.domain.insights.PhotoInsights
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.CullingMark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transform
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What Insights shows and how far reading the camera data has come.
 *
 * @param unread photos whose camera data is still to be read ("Reading camera data: 120 of 5,000 photos")
 */
data class InsightsState(val summary: InsightsSummary, val unread: Int, val total: Int)

/**
 * Insights (SPEC §7.8, as iOS `InsightsStore`, iOS SPEC §16.5.1): the library's cameras, lenses, focal lengths,
 * apertures, ISO, shutter speeds, hours and keeper rates, computed on the device from the camera data that
 * [com.nextcloud.photos.core.data.library.CaptureOffsets] reads after each sync, and the ratings (§7.8).
 */
@Singleton
class InsightsRepository @Inject constructor(
    private val databases: LibraryDatabases,
    private val culling: CullingRepository,
) {
    /** The summary, again when photos are read or rated; at most every 3 s while the camera data is being read. */
    fun insights(account: AccountId, zone: ZoneId = ZoneId.systemDefault()): Flow<InsightsState> {
        val dao = databases.get(account).mediaCaptureDao()
        return combine(dao.observeInsights(), dao.observeInsightsUnread(), culling.marks(account), ::Triple)
            .conflate()
            .transform { (rows, unread, marks) ->
                emit(InsightsState(summarize(rows, marks, zone), unread, rows.size + unread))
                // The newest change waits (conflated) until the screen has had the last one for a moment.
                if (unread > 0) delay(REFRESH_MS)
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)
    }

    private fun summarize(rows: List<InsightsCaptureRow>, marks: Map<Long, CullingMark>, zone: ZoneId) =
        PhotoInsights.summarize(
            rows.asSequence().map { row ->
                InsightsRow(facts(row, zone), marks[row.fileId] ?: CullingMark.NONE)
            },
        )

    private fun facts(row: InsightsCaptureRow, zone: ZoneId): ExifFacts {
        val camera = row.camera
        return ExifFacts(
            camera = camera?.camera,
            lens = camera?.lens,
            focalLength = camera?.focalLength,
            focalLength35 = camera?.focalLength35,
            aperture = camera?.aperture,
            iso = camera?.iso,
            exposure = camera?.exposure,
            hour = PhotoInsights.hour(row.localTime, row.captureTime, row.captureOffset) { time ->
                zone.rules.getOffset(Instant.ofEpochSecond(time)).totalSeconds
            },
        )
    }

    private companion object {
        /** Numbers refresh at most this often while the camera data is read (as iOS). */
        const val REFRESH_MS = 3_000L
    }
}
