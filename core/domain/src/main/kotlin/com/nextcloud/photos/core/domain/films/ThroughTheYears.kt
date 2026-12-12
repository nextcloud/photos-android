/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.films

import java.time.LocalDate
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import java.time.Period as DatePeriod

/**
 * "Through the years" (SPEC §8, as iOS §16.6 FS-1, ported from photos-apple `ThroughTheYears`): a time-lapse of one
 * named person's face across the years. One photo per month (or season, or year for long spans), the face in it turned
 * so the eyes are level and scaled and moved so the eyes are in the same place and the same distance apart in every
 * frame; the frames dissolve into each other with the date, and the age when the birthday is known, on screen. Pure
 * selection, geometry and wording; the faces are found on the device.
 */
@Suppress("TooManyFunctions", "MagicNumber") // iOS's numbers, named where they mean something
object ThroughTheYears {
    /**
     * A photo of the person, as Recognize found them in it: [face] is Recognize's box (0…1, origin top left), null
     * when unknown; [aspectRatio] is width / height.
     */
    data class Sample(
        val fileId: Long,
        val date: LocalDate,
        val face: FilmCrop?,
        val isFavorite: Boolean = false,
        val aspectRatio: Double = 4.0 / 3,
    )

    /** How finely the years are divided: one photo each. */
    enum class Period(val months: Int) {
        MONTH(1),
        SEASON(3),
        YEAR(12),
    }

    /** At most this many frames: a time-lapse of a few minutes at most. */
    const val FRAME_LIMIT = 120

    /** At least this many periods with a photo, or there is nothing to watch grow. */
    const val MINIMUM_FRAMES = 3

    /**
     * A face smaller than this share of the photo's width makes a blurry frame when enlarged; it is used only when the
     * period has nothing better.
     */
    const val SMALL_FACE = 0.06

    /** The photos looked at per period: when the best face cannot be lined up, the next ones are tried. */
    const val PER_PERIOD = 3

    private const val MONTHS_FOR_MONTHS = 48
    private const val MONTHS_FOR_SEASONS = 144

    /**
     * The period that gives a film of a good length: months while the photos span up to four years (at most 48
     * frames), then seasons up to twelve years, then years.
     */
    fun period(spanning: List<Sample>): Period {
        val first = spanning.minOfOrNull { it.date } ?: return Period.MONTH
        val last = spanning.maxOf { it.date }
        val months = DatePeriod.between(first, last).toTotalMonths() + 1
        return when {
            months <= MONTHS_FOR_MONTHS -> Period.MONTH
            months <= MONTHS_FOR_SEASONS -> Period.SEASON
            else -> Period.YEAR
        }
    }

    /** The first day of the period [date] falls into. */
    fun periodStart(date: LocalDate, period: Period): LocalDate {
        val month = (date.monthValue - 1) / period.months * period.months + 1
        return LocalDate.of(date.year, month, 1)
    }

    /** A frame of the film: the photo chosen for the period starting on [period]. */
    data class Pick(val sample: Sample, val period: LocalDate)

    /**
     * The best photo of each period, oldest first: the larger, more central face, favourites a little ahead. Too many
     * periods (very long spans) are thinned evenly to [limit].
     */
    fun pick(samples: List<Sample>, period: Period? = null, limit: Int = FRAME_LIMIT): List<Pick> =
        candidates(samples, period, limit).mapNotNull { it.firstOrNull() }

    /**
     * Every period's photos, best first ([score]), periods oldest first and thinned evenly to [limit]: when the best
     * face of a period cannot be lined up (turned away), the next one is tried.
     */
    fun candidates(
        samples: List<Sample>,
        period: Period? = null,
        limit: Int = FRAME_LIMIT,
        perPeriod: Int = PER_PERIOD,
    ): List<List<Pick>> {
        val chosen = period ?: period(samples)
        val groups = samples.groupBy { periodStart(it.date, chosen) }
        var result = groups.keys.sorted().map { key ->
            groups.getValue(key)
                .sortedWith(compareByDescending<Sample> { score(it) }.thenBy { it.date })
                .take(perPeriod)
                .map { Pick(it, key) }
        }
        if (result.size > limit && limit > 1) {
            // Evenly through the years, keeping the first and the last.
            val count = result.size
            val all = result
            result = (0 until limit).map { all[(it.toDouble() * (count - 1) / (limit - 1)).roundToInt()] }
        }
        return result
    }

    /** How well a photo shows the face: its size (up to a portrait's), how central it is, favourites first. */
    fun score(sample: Sample): Double {
        val face = sample.face
        if (face == null || face.width <= 0 || face.height <= 0) return if (sample.isFavorite) 0.05 else 0.0
        // Face width as a share of the photo's shorter side (a portrait counts as much as a close landscape).
        val shorter = min(1.0, 1 / max(sample.aspectRatio, 0.01))
        val size = min(face.width / max(shorter, 0.01), 0.45)
        val small = if (face.width < SMALL_FACE) 0.25 else 1.0
        val offCentre = hypot(face.midX - 0.5, face.midY - 0.45)
        val centred = 1 - min(offCentre, 0.7) * 0.5
        return size * small * centred * (if (sample.isFavorite) 1.25 else 1.0)
    }

    // Alignment

    /** A point in pixels, origin top left. */
    data class Point(val x: Double, val y: Double)

    /** Where a face's eyes are in its photo (pixels, origin top left), left and right as they appear in the photo. */
    class Eyes(first: Point, second: Point) {
        val left: Point = if (first.x <= second.x) first else second
        val right: Point = if (first.x <= second.x) second else first

        val distance: Double get() = hypot(right.x - left.x, right.y - left.y)
        val middle: Point get() = Point((left.x + right.x) / 2, (left.y + right.y) / 2)

        /** The tilt of the line through the eyes (radians, positive: the right eye is lower). */
        val angle: Double get() = atan2(right.y - left.y, right.x - left.x)

        override fun equals(other: Any?): Boolean = other is Eyes && other.left == left && other.right == right

        override fun hashCode(): Int = 31 * left.hashCode() + right.hashCode()

        companion object {
            /** Where the eyes about are in a face box, when no landmarks were found. */
            fun estimated(box: FilmCrop, imageWidth: Double, imageHeight: Double): Eyes {
                val y = (box.y + box.height * 0.4) * imageHeight
                return Eyes(
                    Point((box.x + box.width * 0.31) * imageWidth, y),
                    Point((box.x + box.width * 0.69) * imageWidth, y),
                )
            }
        }
    }

    /** Where the eyes go in every frame: their middle at this share of the frame's width and height… */
    val EYE_LINE = Point(0.5, 0.42)

    /** …and this far apart, as a share of the frame's shorter side. */
    const val EYE_DISTANCE = 0.17

    /**
     * A similarity transform (rotation, uniform scale, translation) from photo pixels to frame pixels, both with the
     * origin top left: x' = a·x − b·y + tx, y' = b·x + a·y + ty.
     */
    data class Transform(val a: Double, val b: Double, val tx: Double, val ty: Double) {
        fun apply(point: Point): Point = Point(a * point.x - b * point.y + tx, b * point.x + a * point.y + ty)

        val scale: Double get() = hypot(a, b)
        val rotation: Double get() = atan2(b, a)
    }

    /**
     * Turns, scales and moves a photo so its eyes are level, [EYE_DISTANCE] apart and centred on [EYE_LINE] in a
     * frame of [width] × [height] pixels.
     */
    fun alignment(eyes: Eyes, width: Double, height: Double): Transform {
        val target = EYE_DISTANCE * min(width, height)
        val scale = target / max(eyes.distance, 0.0001)
        // Rotate by −angle: the eyes become level.
        val a = scale * cos(-eyes.angle)
        val b = scale * sin(-eyes.angle)
        val middle = eyes.middle
        val destination = Point(EYE_LINE.x * width, EYE_LINE.y * height)
        return Transform(
            a,
            b,
            destination.x - (a * middle.x - b * middle.y),
            destination.y - (b * middle.x + a * middle.y),
        )
    }

    /**
     * How much of the frame the photo covers once aligned (0…1), sampled on a grid: frames whose face was close to an
     * edge show more of the blurred fill.
     */
    @Suppress("LongParameterList")
    fun coverage(transform: Transform, imageWidth: Double, imageHeight: Double, width: Double, height: Double): Double {
        // The inverse transform maps frame pixels back into the photo.
        val scale2 = transform.a * transform.a + transform.b * transform.b
        if (scale2 <= 0) return 0.0
        var inside = 0
        val steps = 12
        for (row in 0 until steps) {
            for (column in 0 until steps) {
                val x = (column + 0.5) / steps * width - transform.tx
                val y = (row + 0.5) / steps * height - transform.ty
                val px = (transform.a * x + transform.b * y) / scale2
                val py = (-transform.b * x + transform.a * y) / scale2
                if (px in 0.0..imageWidth && py in 0.0..imageHeight) inside++
            }
        }
        return inside.toDouble() / (steps * steps)
    }

    // Timing

    /** How fast the faces change: [hold] seconds per face. */
    enum class Speed(val hold: Double) {
        SLOW(1.6),
        NORMAL(1.0),
        FAST(0.55),
        ;

        /** The dissolve into the next face: most of the time on screen, so the face seems to grow up. */
        val crossfade: Double get() = hold * 0.6
    }

    /** The title stays this long… */
    const val TITLE_HOLD = 3.2

    /** …and the last face this long. */
    const val LAST_HOLD = 2.6

    /** The film of [frames] faces with a title first (card 0). */
    fun plan(frames: Int, speed: Speed): FilmPlan =
        FilmPlan.ofTimeLapse(frames + 1, speed.hold, speed.crossfade, TITLE_HOLD, LAST_HOLD)

    // Age

    /** An age: whole [years] from 2 on, else [months]. */
    data class Age(val years: Int? = null, val months: Int? = null)

    /** The age on [date] of someone born on [birthday]: whole years from 2 on, months below that; null before birth. */
    fun age(date: LocalDate, birthday: LocalDate): Age? {
        if (date.isBefore(birthday)) return null
        val parts = DatePeriod.between(birthday, date)
        if (parts.years >= 2) return Age(years = parts.years)
        return Age(months = parts.years * 12 + parts.months)
    }
}
