/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui.memories

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.ui.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * How memories are named (SPEC §7.12, as iOS `Memories.yearsAgoTitle`, `tripTitle` and `DateRangeLabel`): "3 years
 * ago", a trip's places ("Lisbon & Porto", else its dates), "2025 in review", "Anna's birthday"; and the date line
 * under the title.
 */
object MemoryText {
    /** The memory's title in the device's language. */
    fun title(resources: Resources, memory: Memory, locale: Locale): String = when (val kind = memory.kind) {
        is MemoryKind.YearsAgo -> resources.getQuantityString(R.plurals.memory_years_ago, kind.years, kind.years)

        is MemoryKind.Trip -> when (kind.places.size) {
            0 -> dates(resources, memory.firstDay, memory.lastDay, locale)
            1 -> kind.places[0]
            else -> resources.getString(R.string.memory_trip_places, kind.places[0], kind.places[1])
        }

        // The year as it is, without grouping ("2025", not "2,025").
        is MemoryKind.YearRecap -> resources.getString(R.string.memory_year_in_review, kind.year.toString())

        is MemoryKind.Birthday -> resources.getString(R.string.memory_birthday, kind.person)
    }

    /** The dates under the title, or null when the title already is them (a trip without places). */
    fun dateLine(resources: Resources, memory: Memory, locale: Locale): String? {
        val dates = dates(resources, memory.firstDay, memory.lastDay, locale)
        return dates.takeIf { it != title(resources, memory, locale) }
    }

    /**
     * The name of the album a memory is saved as, before it is made free (ME-4): a trip's or recap's title; for On this
     * day its dates, as "1 year ago" says nothing once the year has passed.
     */
    fun albumTitle(resources: Resources, memory: Memory, locale: Locale): String = when (memory.kind) {
        is MemoryKind.YearsAgo -> dates(resources, memory.firstDay, memory.lastDay, locale)
        else -> title(resources, memory, locale)
    }

    /**
     * One day ("24 Nov 2013") or a range ("25 Nov – 26 Nov 2024" within a year, else both dates in full), always with
     * the same date format (iOS `DateRangeLabel`).
     */
    fun dates(resources: Resources, first: LocalDate, last: LocalDate, locale: Locale): String {
        val full = formatter(locale, FULL_SKELETON)
        if (!last.isAfter(first)) return full.format(first)
        val start = if (first.year == last.year) formatter(locale, SHORT_SKELETON).format(first) else full.format(first)
        return resources.getString(R.string.memory_date_range, start, full.format(last))
    }

    private fun formatter(locale: Locale, skeleton: String): DateTimeFormatter =
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)

    private const val FULL_SKELETON = "dMMMy"
    private const val SHORT_SKELETON = "dMMM"
}

@Composable
@ReadOnlyComposable
private fun locale(): Locale = LocalConfiguration.current.locales[0]

/** The memory's title in the device's language. */
@Composable
@ReadOnlyComposable
fun memoryTitle(memory: Memory): String = MemoryText.title(LocalResources.current, memory, locale())

/** The dates under the memory's title, or null when the title already is them. */
@Composable
@ReadOnlyComposable
fun memoryDateLine(memory: Memory): String? = MemoryText.dateLine(LocalResources.current, memory, locale())

/** The name an album made of the memory gets (ME-4). */
@Composable
@ReadOnlyComposable
fun memoryAlbumTitle(memory: Memory): String = MemoryText.albumTitle(LocalResources.current, memory, locale())
