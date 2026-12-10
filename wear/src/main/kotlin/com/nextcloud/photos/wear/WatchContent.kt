/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wear

import android.content.res.Resources
import com.nextcloud.photos.core.domain.companion.WatchDigestPlan
import com.nextcloud.photos.core.model.WatchDigest
import java.time.LocalDate
import java.time.ZoneId

/** What the tile and the complication show (SPEC §10, as iOS's watch complication). */
sealed interface WatchContent {
    /** App lock is on on the phone: a lock, nothing of the library. */
    data object Locked : WatchContent

    /** No account on the phone, or nothing received yet: open the app on the phone. */
    data class OpenPhone(val signedOut: Boolean) : WatchContent

    /** Nothing to show today. */
    data object Empty : WatchContent

    /**
     * The photo of the day, with [title] ("3 years ago" for a photo of this day in earlier years, else "Photo of the
     * day") and its [place].
     */
    data class Photo(val photo: WatchDigest.Photo, val title: String, val yearsAgo: Int?, val place: String?) :
        WatchContent

    companion object {
        fun of(digest: WatchDigest?, day: LocalDate, zone: ZoneId, resources: Resources): WatchContent = when {
            digest == null -> OpenPhone(signedOut = false)

            digest.locked -> Locked

            digest.signedOut -> OpenPhone(signedOut = true)

            else -> WatchDigestPlan.photoOfTheDay(digest, day)?.let { photo ->
                val years = WatchDigestPlan.yearsAgo(photo, day, zone)
                    .takeIf { photo.section == WatchDigest.Section.ON_THIS_DAY && digest.day == day.toEpochDay() }
                    ?.takeIf { it > 0 }
                val title = years?.let { resources.getQuantityString(R.plurals.years_ago, it, it) }
                    ?: resources.getString(R.string.photo_of_the_day)
                Photo(photo, title, years, photo.place)
            } ?: Empty
        }
    }
}
