/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.exif

import com.nextcloud.photos.core.model.PhotoExif
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

/** Photographic notation for the info pane, as iOS shows it: "280 mm · ƒ/5.6 · 1/500 s · ISO 8000". */
object ExifFormat {
    fun exposure(exif: PhotoExif, locale: Locale = Locale.getDefault()): String? {
        val oneDecimal = NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 1
            maximumFractionDigits = 1
        }
        return listOfNotNull(
            exif.focalLength?.let { focal ->
                val equivalent = exif.focalLength35?.takeIf { it != focal.roundToInt() }
                "${focal.roundToInt()} mm" + (equivalent?.let { " ($it mm)" } ?: "")
            },
            exif.fNumber?.let { "ƒ/${oneDecimal.format(it)}" },
            exif.exposureTime?.let { if (it >= 1) "${oneDecimal.format(it)} s" else "1/${(1 / it).roundToInt()} s" },
            exif.iso?.let { "ISO $it" },
        ).takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }
}
