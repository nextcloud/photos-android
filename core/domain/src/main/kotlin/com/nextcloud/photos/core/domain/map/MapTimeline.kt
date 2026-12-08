/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.map

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * The months of the map's time range slider (MP-1, as iOS `MapTimeline`): from the month of the oldest geotagged photo
 * ([start]) to that of the newest, [months] in all. Month 0 is the oldest.
 */
data class MapTimeline(val start: YearMonth, val months: Int, val zone: ZoneId) {

    /** The first month and the last month counted, in order and within the slider. */
    fun clamp(from: Int, to: Int): IntRange {
        val lower = minOf(from, to).coerceIn(0, months - 1)
        val upper = maxOf(from, to).coerceIn(0, months - 1)
        return lower..upper
    }

    fun month(index: Int): YearMonth = start.plusMonths(index.toLong())

    /** From the start of month [from] to the start of the month after [to] (epoch seconds, end excluded). */
    fun period(from: Int, to: Int): LongRange {
        val months = clamp(from, to)
        val begin = month(months.first).atDay(1).atStartOfDay(zone).toEpochSecond()
        val end = month(months.last).plusMonths(1).atDay(1).atStartOfDay(zone).toEpochSecond()
        return begin until end
    }

    /** Whether the range [from]…[to] covers every month: no filter. */
    fun isAll(from: Int, to: Int): Boolean = clamp(from, to) == 0..months - 1

    companion object {
        /** The slider for photos taken from [oldest] to [newest] (epoch seconds); null when there are none. */
        fun of(oldest: Long?, newest: Long?, zone: ZoneId): MapTimeline? {
            if (oldest == null || newest == null || newest < oldest) return null
            val first = YearMonth.from(Instant.ofEpochSecond(oldest).atZone(zone))
            val last = YearMonth.from(Instant.ofEpochSecond(newest).atZone(zone))
            return MapTimeline(first, ChronoUnit.MONTHS.between(first, last).toInt() + 1, zone)
        }
    }
}
