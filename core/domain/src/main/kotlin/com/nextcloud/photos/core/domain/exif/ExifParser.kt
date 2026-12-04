/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.exif

import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.PhotoExif
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Turns the server's EXIF tags (`nc:metadata-photos-exif` and `-ifd0` merged, tag name → raw value) into [PhotoExif].
 * Same rules as iOS `ExifFacts.parse` (photos-apple SPEC §16.5.1 "Parsing"): rationals and APEX values understood,
 * placeholders and absurd values dropped, maker and model said once.
 */
object ExifParser {
    fun parse(tags: Map<String, String>): PhotoExif = PhotoExif(
        camera = cameraName(tags["Make"], tags["Model"]),
        lens = lensName(first(tags, LENS_TAGS)),
        focalLength = number(tags["FocalLength"])?.takeIf { it > MIN_FOCAL && it < MAX_FOCAL },
        focalLength35 = number(first(tags, FOCAL_35_TAGS))
            ?.takeIf { it >= MIN_FOCAL_35 && it < MAX_FOCAL }?.roundToInt(),
        fNumber = aperture(tags),
        exposureTime = exposure(tags),
        iso = number(first(tags, ISO_TAGS))?.takeIf { it >= 1 && it < MAX_ISO }?.roundToInt(),
        flashFired = tags["Flash"]?.trim()?.toIntOrNull()?.let { it and FLASH_FIRED != 0 },
        offset = parseOffset(tags["OffsetTimeOriginal"])?.let(::formatOffset),
        localTime = CaptureTime.parseLocal(tags["DateTimeOriginal"]),
    )

    private fun aperture(tags: Map<String, String>): Double? {
        number(tags["FNumber"])?.takeIf { it in APERTURE_RANGE }?.let { return it }
        // APEX: N = 2^(Av/2).
        val apex = number(tags["ApertureValue"])?.takeIf { it > MIN_APEX_AV && it < MAX_APEX } ?: return null
        return 2.0.pow(apex / 2).takeIf { it in APERTURE_RANGE }
    }

    private fun exposure(tags: Map<String, String>): Double? {
        number(tags["ExposureTime"])?.takeIf { it > 0 && it <= MAX_EXPOSURE_S }?.let { return it }
        // APEX: t = 2^-Tv.
        val apex = number(tags["ShutterSpeedValue"])?.takeIf { it > MIN_APEX_TV && it < MAX_APEX } ?: return null
        return 2.0.pow(-apex)
    }

    private fun first(tags: Map<String, String>, names: List<String>): String? =
        names.firstNotNullOfOrNull { name -> tags[name]?.trim()?.takeIf { it.isNotEmpty() } }

    /** `"28/10"` → 2.8, `"100"` → 100; null for "0/0" and text. */
    fun number(raw: String?): Double? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parts = value.split('/')
        val result = when (parts.size) {
            1 -> value.toDoubleOrNull()

            2 -> {
                val numerator = parts[0].trim().toDoubleOrNull()
                val denominator = parts[1].trim().toDoubleOrNull()
                if (numerator == null || denominator == null || denominator == 0.0) null else numerator / denominator
            }

            else -> null
        }
        return result?.takeIf { it.isFinite() }
    }

    /**
     * "Nikon D700" from "NIKON CORPORATION" / "NIKON D700"; "iPhone 14 Pro" from "Apple" / "iPhone 14 Pro"; "Sony
     * ILCE-7RM3" from "SONY" / "ILCE-7RM3". The maker is said once, in its usual spelling.
     */
    fun cameraName(rawMake: String?, rawModel: String?): String? {
        val make = rawMake.orEmpty().trim { it.isWhitespace() || it.isISOControl() }
        val model = rawModel.orEmpty().trim { it.isWhitespace() || it.isISOControl() }
        val makeWord = make.split(' ', ',', '-').firstOrNull { it.isNotEmpty() }?.lowercase()
        val brand = makeWord?.let { BRANDS[it] ?: make }?.takeIf { it.isNotEmpty() }
        return when {
            model.isEmpty() -> brand
            else -> repeatedMaker(model, makeWord) ?: withBrand(brand, model, makeWord)
        }
    }

    /** A model that repeats the maker: the maker's word becomes its usual spelling ("NIKON D700" → "Nikon D700"). */
    private fun repeatedMaker(model: String, makeWord: String?): String? {
        val modelWord = model.substringBefore(' ').lowercase()
        val known = BRANDS[modelWord] ?: return null
        val sameMaker = makeWord == null || makeWord == modelWord || BRANDS[makeWord] == known
        return if (sameMaker) known + model.drop(modelWord.length) else null
    }

    private fun withBrand(brand: String?, model: String, makeWord: String?): String = when {
        brand == null -> model

        // Apple's models name themselves ("iPhone 14 Pro", "iPad Air").
        brand == "Apple" -> model

        model.startsWith(brand, ignoreCase = true) -> model

        model.substringBefore(' ').lowercase() == makeWord -> model

        else -> "$brand $model"
    }

    /** A lens name, or null for the placeholders some cameras write ("----", "0", "Unknown"). */
    fun lensName(raw: String?): String? {
        val trimmed = raw?.trim { it.isWhitespace() || it.isISOControl() } ?: return null
        return trimmed.takeIf {
            it.length >= 2 &&
                it.any(Char::isLetterOrDigit) &&
                it.lowercase() !in LENS_PLACEHOLDERS &&
                !it.all { c -> c == '-' || c == '0' }
        }
    }

    /** EXIF `OffsetTimeOriginal` (`+09:00`, `-0530`) in seconds; valid: |offset| ≤ 14 h, minutes < 60. */
    fun parseOffset(raw: String?): Int? {
        val match = OFFSET.matchEntire(raw?.trim().orEmpty()) ?: return null
        val (sign, hours, minutes) = match.destructured
        val h = hours.toInt()
        val m = minutes.toInt()
        if (m >= MINUTES_PER_HOUR || h * MINUTES_PER_HOUR + m > MAX_OFFSET_MINUTES) return null
        val seconds = (h * MINUTES_PER_HOUR + m) * SECONDS_PER_MINUTE
        return if (sign == "-") -seconds else seconds
    }

    private fun formatOffset(seconds: Int): String {
        val minutes = kotlin.math.abs(seconds) / SECONDS_PER_MINUTE
        val sign = if (seconds < 0) "-" else "+"
        return "%s%02d:%02d".format(sign, minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR)
    }

    /** Makers as people say them, for the names cameras write ("NIKON CORPORATION", "OLYMPUS IMAGING CORP."). */
    private val BRANDS = mapOf(
        "nikon" to "Nikon", "canon" to "Canon", "sony" to "Sony", "fujifilm" to "Fujifilm", "fuji" to "Fujifilm",
        "olympus" to "Olympus", "om" to "OM System", "panasonic" to "Panasonic", "leica" to "Leica", "ricoh" to "Ricoh",
        "pentax" to "Pentax", "samsung" to "Samsung", "google" to "Google", "huawei" to "Huawei", "xiaomi" to "Xiaomi",
        "oneplus" to "OnePlus", "dji" to "DJI", "gopro" to "GoPro", "hasselblad" to "Hasselblad", "sigma" to "Sigma",
        "kodak" to "Kodak", "motorola" to "Motorola", "nokia" to "Nokia", "lg" to "LG", "htc" to "HTC",
        "minolta" to "Minolta", "konica" to "Konica Minolta", "casio" to "Casio", "apple" to "Apple",
        "phase" to "Phase One", "blackmagic" to "Blackmagic", "insta360" to "Insta360", "nothing" to "Nothing",
        "oppo" to "OPPO", "vivo" to "vivo", "realme" to "realme", "honor" to "HONOR",
    )

    /** The server names tags as PHP's exif_read_data does; characters other than letters become "_". */
    private val LENS_TAGS = listOf("LensModel", "UndefinedTag_0xA434", "UndefinedTag:0xA434", "Lens")
    private val FOCAL_35_TAGS = listOf("FocalLengthIn35mmFilm", "FocalLengthIn35mmFormat")
    private val ISO_TAGS = listOf("ISOSpeedRatings", "PhotographicSensitivity", "ISOSpeed")
    private val LENS_PLACEHOLDERS = setOf("0", "----", "unknown", "n/a", "none", "lens")
    private val OFFSET = Regex("""([+-])(\d{2}):?(\d{2})""")
    private val APERTURE_RANGE = 0.5..128.0
    private const val MIN_FOCAL = 0.5
    private const val MIN_FOCAL_35 = 5.0
    private const val MAX_FOCAL = 5000.0
    private const val MAX_ISO = 10_000_000.0
    private const val MAX_EXPOSURE_S = 3600.0
    private const val MIN_APEX_AV = -2.0
    private const val MIN_APEX_TV = -12.0
    private const val MAX_APEX = 20.0
    private const val FLASH_FIRED = 1
    private const val MINUTES_PER_HOUR = 60
    private const val SECONDS_PER_MINUTE = 60
    private const val MAX_OFFSET_MINUTES = 14 * 60
}
