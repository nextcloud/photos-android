/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import java.time.LocalDate

/**
 * A group of photos shown as a memory (SPEC §7.12, as iOS `Memory`): On this day, a trip, the year in review or a
 * person's birthdays, computed on the device from the library index.
 *
 * @param id stable while the photos stay the same: "years-3", "trip-<first photo's epoch second>", "recap-2025",
 *   "birthday-<contact's uid>"
 * @param firstDay the day of the first photo where it was taken (TL-2), else in the device's time zone
 * @param lastDay the same for the last photo
 * @param cover the photo shown for the memory
 * @param items the memory's photos and videos, oldest first
 */
data class Memory(
    val id: String,
    val kind: MemoryKind,
    val firstDay: LocalDate,
    val lastDay: LocalDate,
    val cover: Long,
    val items: List<Long>,
    /** The cover's ETag and BlurHash, for its preview. */
    val coverEtag: String = "",
    val coverBlurHash: String? = null,
)

/** What kind of memory it is; the title is made from it by the UI (in the device's language). */
sealed interface MemoryKind {
    /** On this day: photos from around today's date, [years] years ago (ME-1). */
    data class YearsAgo(val years: Int) : MemoryKind

    /** A trip (ME-2), titled by its one or two most frequent [places]; by its dates when it has none. */
    data class Trip(val places: List<String>) : MemoryKind

    /** The year in review of [year] (ME-3). */
    data class YearRecap(val year: Int) : MemoryKind

    /** "Anna's birthday": the [person]'s photos around their birthdays over the years (as iOS §22.3). */
    data class Birthday(val person: String) : MemoryKind
}
