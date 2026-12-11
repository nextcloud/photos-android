/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.extras

import com.nextcloud.photos.core.domain.memories.Memories
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** A photo that could be the photo of the day, as the index knows it (iOS `DailyPhotoCandidate`). */
data class DailyPhotoCandidate(
    val fileId: Long,
    /** The day it was taken, where it was taken. */
    val date: LocalDate,
    val isFavorite: Boolean = false,
    val width: Int = DEFAULT_WIDTH,
    val height: Int = DEFAULT_HEIGHT,
    val name: String = "IMG.jpg",
    val mimeType: String = "image/jpeg",
    val place: String? = null,
    /** Somebody is recognised in it (a person of the Recognize app). */
    val hasPeople: Boolean = false,
) {
    private companion object {
        const val DEFAULT_WIDTH = 4032
        const val DEFAULT_HEIGHT = 3024
    }
}

/** The photo chosen for a day and why (iOS `DailyPhotoChoice`). */
data class DailyPhotoChoice(val fileId: Long, val reason: Reason, val takenOn: LocalDate, val place: String?) {
    sealed interface Reason {
        /** Taken on this day so many years ago. */
        data class YearsAgo(val years: Int) : Reason

        /** Taken a few days before or after this day, so many years ago. */
        data class AroundThisDay(val years: Int) : Reason

        /** A favourite (no photo of this day was good enough). */
        data object Favorite : Reason
    }
}

/**
 * Picks the "Photo of the day" (SPEC §8, as iOS §15.8.4 `PhotoOfTheDay`): a good photo taken on this calendar day in an
 * earlier year, else within a few days of it, else a favourite that was not shown lately. Deterministic for a day.
 *
 * Callers pass only photos the library shows (no archived photos, no videos, no Live Photo videos).
 */
object PhotoOfTheDay {
    /** A photo shown in this many days is not shown again (unless nothing else is left). */
    const val REPEAT_WINDOW_DAYS = 60L

    /** Minutes after midnight of the default time (9:00). */
    const val DEFAULT_TIME = 9 * 60

    private const val MINUTES_PER_DAY = 24 * 60
    private const val MIN_PIXELS = 500_000.0
    private const val GOOD_PIXELS = 2_000_000.0
    private const val FAVORITE_SCORE = 3.0
    private const val PEOPLE_SCORE = 1.5
    private const val PLACE_SCORE = 0.25
    private const val MIN_ASPECT = 0.45
    private const val MAX_ASPECT = 2.2

    /** Days from 1970-01-01 to 2001-01-01, iOS's reference date (the hash of the day is iOS's). */
    private const val REFERENCE_EPOCH_DAY = 11_323L

    private val SCREENSHOT_NAMES = listOf(
        "screenshot",
        "screen shot",
        "bildschirmfoto",
        "capture d",
        "captura de pantalla",
        "schermafbeelding",
    )

    /**
     * How good a photo is as a photo of the day: favourites, people, a proper camera picture of reasonable shape.
     * Screenshots and tiny images score below zero and are never chosen.
     */
    fun quality(candidate: DailyPhotoCandidate): Double {
        if (isScreenshotLike(candidate)) return -1.0
        val sized = candidate.width > 0 && candidate.height > 0
        val pixels = candidate.width.toDouble() * candidate.height.toDouble()
        if (sized && pixels < MIN_PIXELS) return -1.0
        var score = 1.0
        if (candidate.isFavorite) score += FAVORITE_SCORE
        if (candidate.hasPeople) score += PEOPLE_SCORE
        if (pixels >= GOOD_PIXELS) score += 1
        if (!candidate.place.isNullOrEmpty()) score += PLACE_SCORE
        if (sized) {
            val aspect = candidate.width.toDouble() / candidate.height.toDouble()
            // Panoramas and slivers look poor in a notification.
            if (aspect < MIN_ASPECT || aspect > MAX_ASPECT) score -= 1
        }
        return score
    }

    /** Screenshots and graphics: PNG/GIF files and names like "Screenshot…". */
    fun isScreenshotLike(candidate: DailyPhotoCandidate): Boolean {
        val mime = candidate.mimeType.lowercase()
        if (mime == "image/png" || mime == "image/gif") return true
        val name = candidate.name.lowercase()
        return SCREENSHOT_NAMES.any { name.contains(it) }
    }

    /**
     * True when a photo taken on [date] belongs in the On this day pool of [day]: within
     * [Memories.ON_THIS_DAY_WINDOW_DAYS] of the same date in one of the last twice [Memories.ON_THIS_DAY_YEARS] years.
     */
    fun isAroundThisDay(date: LocalDate, day: LocalDate): Boolean {
        val years = day.year - date.year
        val backs = maxOf(1, years - 1)..minOf(Memories.ON_THIS_DAY_YEARS * 2, years + 1)
        return backs.any { back ->
            abs(ChronoUnit.DAYS.between(day.minusYears(back.toLong()), date)) <= Memories.ON_THIS_DAY_WINDOW_DAYS
        }
    }

    /**
     * Chooses the photo for [day].
     * @param onThisDay photos taken within a few days of this day's date in earlier years (more are filtered)
     * @param favorites favourites to fall back on
     * @param recentlyShown photos shown as the photo of the day in the last [REPEAT_WINDOW_DAYS] days
     */
    fun choose(
        day: LocalDate,
        onThisDay: List<DailyPhotoCandidate>,
        favorites: List<DailyPhotoCandidate>,
        recentlyShown: Set<Long>,
    ): DailyPhotoChoice? {
        val year = day.year
        // The same calendar day first; the days next to it only when that day has nothing good.
        val sameDay = onThisDay.filter {
            it.date.monthValue == day.monthValue && it.date.dayOfMonth == day.dayOfMonth && it.date.year < year
        }
        val nearby = onThisDay.filter { it.date.year < year }
        for ((pool, exact) in listOf(sameDay to true, nearby to false)) {
            val best = best(pool, day, recentlyShown) ?: continue
            val years = year - best.date.year
            val reason = if (exact) {
                DailyPhotoChoice.Reason.YearsAgo(
                    years,
                )
            } else {
                DailyPhotoChoice.Reason.AroundThisDay(years)
            }
            return DailyPhotoChoice(best.fileId, reason, best.date, best.place)
        }
        val favoritePool = favorites.filter { it.isFavorite }
        val best = best(favoritePool, day, recentlyShown) ?: best(favoritePool, day, emptySet()) ?: return null
        return DailyPhotoChoice(best.fileId, DailyPhotoChoice.Reason.Favorite, best.date, best.place)
    }

    /** The best-scoring photo not shown lately; ties are broken by a hash of the day, so equal photos take turns. */
    internal fun best(pool: List<DailyPhotoCandidate>, day: LocalDate, excluding: Set<Long>): DailyPhotoCandidate? {
        val seed = dayNumber(day)
        return pool.asSequence()
            .filter { it.fileId !in excluding && quality(it) >= 0 }
            .maxWithOrNull(
                compareBy<DailyPhotoCandidate> { quality(it) }.thenBy { mix(seed, it.fileId) },
            )
    }

    /** Days since 2001-01-01, as iOS counts the day. */
    internal fun dayNumber(day: LocalDate): Long = day.toEpochDay() - REFERENCE_EPOCH_DAY

    /** A stable mix of the day and the file id (SplitMix64's finaliser), bit for bit as iOS. */
    internal fun mix(seed: Long, fileId: Long): ULong {
        var z = (seed * MIX_SEED + fileId).toULong()
        z = (z xor (z shr MIX_SHIFT_1)) * MIX_1
        z = (z xor (z shr MIX_SHIFT_2)) * MIX_2
        return z xor (z shr MIX_SHIFT_3)
    }

    private const val MIX_SEED = 0x9E37_79B9L
    private const val MIX_1 = 0xBF58_476D_1CE4_E5B9UL
    private const val MIX_2 = 0x94D0_49BB_1331_11EBUL
    private const val MIX_SHIFT_1 = 30
    private const val MIX_SHIFT_2 = 27
    private const val MIX_SHIFT_3 = 31

    /** The setting's time, kept within a day (as iOS `PhotoOfTheDaySettings.time`). */
    fun clampTime(minutes: Int): Int = minutes.coerceIn(0, MINUTES_PER_DAY - 1)

    /**
     * When the next notification goes out: today at [minutes] after midnight if that is still to come, else tomorrow
     * (iOS schedules the next days at once; Android runs the choice at that time, so only the next one is planned).
     */
    fun nextFire(now: LocalDateTime, minutes: Int): LocalDateTime {
        val time = clampTime(minutes)
        val today = now.toLocalDate().atTime(LocalTime.of(time / MINUTES_IN_HOUR, time % MINUTES_IN_HOUR))
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    private const val MINUTES_IN_HOUR = 60

    /** File ids of the history (day to file id) that still count as "shown lately" for [day]: earlier days only. */
    fun recentlyShown(history: Map<LocalDate, Long>, day: LocalDate): Set<Long> {
        val earliest = day.minusDays(REPEAT_WINDOW_DAYS)
        return history.filterKeys { !it.isBefore(earliest) && it.isBefore(day) }.values.toSet()
    }

    /** The history without the days that no longer matter. */
    fun pruned(history: Map<LocalDate, Long>, today: LocalDate): Map<LocalDate, Long> {
        val earliest = today.minusDays(REPEAT_WINDOW_DAYS)
        return history.filterKeys { !it.isBefore(earliest) }
    }
}
