/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.insights

import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.CullingMark
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * What Insights knows of a photo's capture (SPEC §7.8 Insights, as iOS `ExifFacts`, iOS SPEC §16.5.1): read from the
 * server's EXIF and kept in the index (`media_capture`).
 *
 * @param focalLength35 the 35 mm equivalent, when the camera wrote it
 * @param exposure seconds
 * @param hour the hour of the day on the camera's clock (0–23): the local time where the photo was taken
 */
data class ExifFacts(
    val camera: String? = null,
    val lens: String? = null,
    val focalLength: Double? = null,
    val focalLength35: Double? = null,
    val aperture: Double? = null,
    val iso: Int? = null,
    val exposure: Double? = null,
    val hour: Int? = null,
) {
    /** The focal length the charts use: the 35 mm equivalent where the camera wrote one, else the real one. */
    val chartFocalLength: Double? get() = focalLength35 ?: focalLength

    val hasCameraData: Boolean
        get() = camera != null || lens != null || chartFocalLength != null || aperture != null || iso != null ||
            exposure != null
}

/**
 * The steps a photographer thinks in (as iOS `StopScale`): focal lengths of common lenses, f-stops in thirds, ISO and
 * shutter speeds in full stops. A value belongs to the nearest step on a logarithmic scale, so 1/320 s counts as
 * 1/250 s and ƒ/1.7 as ƒ/1.8.
 */
class StopScale(stops: List<Double>) {
    val stops: List<Double> = stops.sorted()

    /** The step a value belongs to. */
    fun stop(value: Double): Double = stops[index(value)]

    private fun index(value: Double): Int {
        if (value <= 0) return 0
        val target = ln(value)
        return stops.indices.minBy { abs(ln(stops[it]) - target) }
    }

    /**
     * The values that belong to a step: from the geometric middle to the step below up to the one to the step above
     * (lower bound included). The first step takes everything below it, the last everything above.
     */
    fun range(stop: Double): ClosedOpenRange {
        val index = index(stop)
        val lower = if (index == 0) 0.0 else sqrt(stops[index - 1] * stops[index])
        val upper = if (index == stops.lastIndex) Double.POSITIVE_INFINITY else sqrt(stops[index] * stops[index + 1])
        return ClosedOpenRange(lower, upper)
    }

    @Suppress("MagicNumber") // the scales themselves
    companion object {
        /** Focal lengths in millimetres: phone lenses (4–6 mm real), then the classic primes and zoom ends. */
        val FOCAL_LENGTH = StopScale(
            listOf(
                2.0, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0, 12.0, 14.0, 16.0, 18.0, 20.0, 24.0, 28.0, 35.0, 40.0, 50.0, 60.0,
                70.0, 85.0, 105.0, 135.0, 150.0, 200.0, 300.0, 400.0, 500.0, 600.0, 800.0, 1200.0,
            ),
        )

        /** f-numbers in thirds of a stop, as cameras set them. */
        val APERTURE = StopScale(
            listOf(
                0.95, 1.0, 1.1, 1.2, 1.4, 1.6, 1.8, 2.0, 2.2, 2.5, 2.8, 3.2, 3.5, 4.0, 4.5, 5.0, 5.6, 6.3, 7.1, 8.0,
                9.0, 10.0, 11.0, 13.0, 14.0, 16.0, 18.0, 20.0, 22.0, 25.0, 29.0, 32.0, 45.0, 64.0,
            ),
        )

        /** ISO in full stops. */
        val ISO = StopScale(
            listOf(25.0, 50.0, 100.0, 200.0, 400.0, 800.0, 1600.0, 3200.0, 6400.0, 12800.0, 25600.0, 51200.0, 102400.0),
        )

        /** Shutter speeds in full stops, in seconds (1/8000 s … 30 s). */
        val SHUTTER = StopScale(
            listOf(
                1.0 / 8000, 1.0 / 4000, 1.0 / 2000, 1.0 / 1000, 1.0 / 500, 1.0 / 250, 1.0 / 125, 1.0 / 60, 1.0 / 30,
                1.0 / 15, 1.0 / 8, 1.0 / 4, 1.0 / 2, 1.0, 2.0, 4.0, 8.0, 15.0, 30.0,
            ),
        )
    }
}

/** `lower <= value < upper`. */
data class ClosedOpenRange(val lower: Double, val upper: Double) {
    operator fun contains(value: Double): Boolean = value >= lower && value < upper
}

/** What a tap on a bar of Insights opens: the photos with that camera, lens, focal length… (as iOS). */
sealed interface InsightsFilter {
    data class Camera(val name: String) : InsightsFilter

    data class Lens(val name: String) : InsightsFilter

    /** A step of [StopScale.FOCAL_LENGTH] (35 for "35 mm"), on [ExifFacts.chartFocalLength]. */
    data class FocalLength(val stop: Double) : InsightsFilter

    data class Aperture(val stop: Double) : InsightsFilter

    data class Iso(val stop: Double) : InsightsFilter

    data class Shutter(val stop: Double) : InsightsFilter

    data class Hour(val hour: Int) : InsightsFilter

    /** The keepers taken with a lens (or, for photos without a lens name, a camera). */
    data class Keepers(val lens: String?, val camera: String?) : InsightsFilter

    /** Whether a photo with these facts and this mark belongs to the filter (the database is asked the same). */
    fun matches(facts: ExifFacts, mark: CullingMark = CullingMark.NONE): Boolean {
        fun inside(value: Double?, scale: StopScale, stop: Double) = value != null && value in scale.range(stop)
        return when (this) {
            is Camera -> facts.camera == name

            is Lens -> facts.lens == name

            is FocalLength -> inside(facts.chartFocalLength, StopScale.FOCAL_LENGTH, stop)

            is Aperture -> inside(facts.aperture, StopScale.APERTURE, stop)

            is Iso -> inside(facts.iso?.toDouble(), StopScale.ISO, stop)

            is Shutter -> inside(facts.exposure, StopScale.SHUTTER, stop)

            is Hour -> facts.hour == hour

            is Keepers -> PhotoInsights.isKeeper(mark) &&
                if (lens != null) facts.lens == lens else facts.lens == null && facts.camera == camera
        }
    }

    /** For navigation keys: "camera:Nikon D700", "focal:35.0", "keepers:<lens>|<camera>" ([decode]). */
    fun encode(): String = when (this) {
        is Camera -> "camera:$name"
        is Lens -> "lens:$name"
        is FocalLength -> "focal:$stop"
        is Aperture -> "aperture:$stop"
        is Iso -> "iso:$stop"
        is Shutter -> "shutter:$stop"
        is Hour -> "hour:$hour"
        is Keepers -> "keepers:${lens?.let { "L$it" }.orEmpty()}|${camera?.let { "C$it" }.orEmpty()}"
    }

    companion object {
        /** The filter of [encode]; null for anything else. */
        fun decode(text: String): InsightsFilter? {
            val kind = text.substringBefore(':', "")
            val value = text.substringAfter(':', "")
            return when (kind) {
                "camera" -> Camera(value)

                "lens" -> Lens(value)

                "focal" -> value.toDoubleOrNull()?.let(::FocalLength)

                "aperture" -> value.toDoubleOrNull()?.let(::Aperture)

                "iso" -> value.toDoubleOrNull()?.let(::Iso)

                "shutter" -> value.toDoubleOrNull()?.let(::Shutter)

                "hour" -> value.toIntOrNull()?.let(::Hour)

                "keepers" -> Keepers(
                    value.substringBefore('|').removePrefix("L").ifEmpty { null },
                    value.substringAfter('|').removePrefix("C").ifEmpty { null },
                )

                else -> null
            }
        }
    }
}

/** One bar of a chart: a camera, a lens or a step of a scale, and how many photos it has. */
data class InsightsBar<K>(val key: K, val count: Int)

/** How many of the photos taken with a lens (or, for photos without a lens name, a camera) were kept. */
data class KeeperRate(val lens: String?, val camera: String?, val total: Int, val keepers: Int) {
    val rate: Double get() = if (total == 0) 0.0 else keepers.toDouble() / total

    val filter: InsightsFilter get() = InsightsFilter.Keepers(lens, if (lens == null) camera else null)

    internal val id: String get() = "${lens.orEmpty()}|${camera.orEmpty()}"
}

/** A photo of the library as Insights sees it. */
data class InsightsRow(val facts: ExifFacts, val mark: CullingMark = CullingMark.NONE)

/**
 * Everything the Insights screen shows.
 *
 * @param analysed photos whose EXIF was read (with or without camera data)
 * @param hours 24 counts, midnight first
 * @param keeperRates best rate first; only lenses with [PhotoInsights.MINIMUM_FOR_RATE] photos or more
 */
data class InsightsSummary(
    val analysed: Int = 0,
    val withCameraData: Int = 0,
    val reviewed: Int = 0,
    val keepers: Int = 0,
    val cameras: List<InsightsBar<String>> = emptyList(),
    val lenses: List<InsightsBar<String>> = emptyList(),
    val focalLengths: List<InsightsBar<Double>> = emptyList(),
    val apertures: List<InsightsBar<Double>> = emptyList(),
    val isos: List<InsightsBar<Double>> = emptyList(),
    val shutterSpeeds: List<InsightsBar<Double>> = emptyList(),
    val hours: List<Int> = List(PhotoInsights.HOURS) { 0 },
    val keeperRates: List<KeeperRate> = emptyList(),
) {
    val isEmpty: Boolean get() = withCameraData == 0
}

/** Insights' aggregates (as iOS `PhotoInsights`): only counts, computed on the device. */
object PhotoInsights {
    const val HOURS = 24
    private const val SECONDS_PER_DAY = 86_400L
    private const val SECONDS_PER_HOUR = 3_600L

    /**
     * The hour on the camera's clock (as iOS): from `DateTimeOriginal` ([localTime], the wall-clock time as that time
     * in UTC, epoch seconds), else from the capture time ([captureTime], epoch seconds) in the photo's own offset
     * ([offsetSeconds]), else in [fallbackOffset] (this device's zone at that time, seconds).
     */
    fun hour(localTime: Long?, captureTime: Long, offsetSeconds: Int?, fallbackOffset: (Long) -> Int): Int {
        val wallClock = localTime ?: (captureTime + (offsetSeconds ?: fallbackOffset(captureTime)))
        return (Math.floorMod(wallClock, SECONDS_PER_DAY) / SECONDS_PER_HOUR).toInt()
    }

    /** Below this many photos a lens's keeper rate is noise. */
    const val MINIMUM_FOR_RATE = 5

    /** A keeper has at least this many stars (or Pick). */
    const val KEEPER_STARS = 3

    /** A keeper: picked, or rated three stars or more without being rejected. */
    fun isKeeper(mark: CullingMark): Boolean =
        mark.flag == CullingFlag.PICK || (mark.flag != CullingFlag.REJECT && mark.rating >= KEEPER_STARS)

    @Suppress("CyclomaticComplexMethod") // one counter per chart, as iOS
    fun summarize(rows: Sequence<InsightsRow>): InsightsSummary {
        var analysed = 0
        var withCameraData = 0
        var reviewed = 0
        var keepers = 0
        val cameras = HashMap<String, Int>()
        val lenses = HashMap<String, Int>()
        val focal = HashMap<Double, Int>()
        val aperture = HashMap<Double, Int>()
        val iso = HashMap<Double, Int>()
        val shutter = HashMap<Double, Int>()
        val hours = IntArray(HOURS)
        val rates = HashMap<Pair<String?, String?>, IntArray>()
        for (row in rows) {
            analysed++
            val facts = row.facts
            val keeper = isKeeper(row.mark)
            if (!row.mark.isEmpty) reviewed++
            if (keeper) keepers++
            if (facts.hasCameraData) withCameraData++
            facts.camera?.let { cameras.merge(it, 1, Int::plus) }
            facts.lens?.let { lenses.merge(it, 1, Int::plus) }
            facts.chartFocalLength?.let { focal.merge(StopScale.FOCAL_LENGTH.stop(it), 1, Int::plus) }
            facts.aperture?.let { aperture.merge(StopScale.APERTURE.stop(it), 1, Int::plus) }
            facts.iso?.let { iso.merge(StopScale.ISO.stop(it.toDouble()), 1, Int::plus) }
            facts.exposure?.let { shutter.merge(StopScale.SHUTTER.stop(it), 1, Int::plus) }
            facts.hour?.takeIf { it in 0 until HOURS }?.let { hours[it]++ }
            if (facts.lens != null || facts.camera != null) {
                val counts = rates.getOrPut(
                    facts.lens to (
                        if (facts.lens ==
                            null
                        ) {
                            facts.camera
                        } else {
                            null
                        }
                        ),
                ) { IntArray(2) }
                counts[0]++
                if (keeper) counts[1]++
            }
        }
        // Only where something was reviewed at all: a rate of 0 % for a library nobody culled says nothing.
        val keeperRates = if (reviewed == 0) emptyList() else keeperRates(rates)
        return InsightsSummary(
            analysed = analysed,
            withCameraData = withCameraData,
            reviewed = reviewed,
            keepers = keepers,
            cameras = byCount(cameras),
            lenses = byCount(lenses),
            focalLengths = byStop(focal),
            apertures = byStop(aperture),
            isos = byStop(iso),
            shutterSpeeds = byStop(shutter),
            hours = hours.toList(),
            keeperRates = keeperRates,
        )
    }

    /** Lenses (or cameras) with enough photos, best rate first. */
    private fun keeperRates(rates: Map<Pair<String?, String?>, IntArray>): List<KeeperRate> =
        rates.filterValues { it[0] >= MINIMUM_FOR_RATE }
            .map { (key, counts) -> KeeperRate(key.first, key.second, counts[0], counts[1]) }
            .sortedWith(compareByDescending<KeeperRate> { it.rate }.thenByDescending { it.total }.thenBy { it.id })

    private fun byCount(counts: Map<String, Int>): List<InsightsBar<String>> = counts
        .map { InsightsBar(it.key, it.value) }
        .sortedWith(
            compareByDescending<InsightsBar<String>> {
                it.count
            }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.key },
        )

    private fun byStop(counts: Map<Double, Int>): List<InsightsBar<Double>> =
        counts.map { InsightsBar(it.key, it.value) }.sortedBy { it.key }
}
