/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.insights

import com.nextcloud.photos.core.domain.insights.InsightsFilter
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToLong

/**
 * How Insights says its values (as iOS `InsightsScreen`): "35 mm", "ƒ/2.8", "ISO 400", "1/250 s", "2 s", "9:00 AM".
 * These are also the titles of a bar's photos.
 */
internal object InsightsLabels {
    fun focalLength(stop: Double, locale: Locale): String = "${number(stop, locale)} mm"

    fun aperture(stop: Double, locale: Locale): String = "ƒ/${number(stop, locale)}"

    fun iso(stop: Double, locale: Locale): String = "ISO ${number(stop, locale)}"

    /** Fractions of a second as photographers write them ("1/250 s"), longer times in seconds ("2 s"). */
    fun shutter(seconds: Double, locale: Locale): String =
        if (seconds < 1) "1/${(1 / seconds).roundToLong()} s" else "${number(seconds, locale)} s"

    fun hour(hour: Int, locale: Locale): String =
        LocalTime.of(hour, 0).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))

    /** The title of a bar's photos; keepers are titled by the screen (it knows the wording). */
    fun title(filter: InsightsFilter, locale: Locale): String? = when (filter) {
        is InsightsFilter.Camera -> filter.name
        is InsightsFilter.Lens -> filter.name
        is InsightsFilter.FocalLength -> focalLength(filter.stop, locale)
        is InsightsFilter.Aperture -> aperture(filter.stop, locale)
        is InsightsFilter.Iso -> iso(filter.stop, locale)
        is InsightsFilter.Shutter -> shutter(filter.stop, locale)
        is InsightsFilter.Hour -> hour(filter.hour, locale)
        is InsightsFilter.Keepers -> null
    }

    /** 2 → "2", 2.8 → "2.8", 0.95 → "0.95", in the locale's decimals. */
    private fun number(value: Double, locale: Locale): String =
        DecimalFormat("0.##", DecimalFormatSymbols.getInstance(locale)).format(value)
}
