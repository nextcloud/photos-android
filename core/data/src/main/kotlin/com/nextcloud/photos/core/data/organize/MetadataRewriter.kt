/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.organize

import androidx.exifinterface.media.ExifInterface
import com.nextcloud.photos.core.model.MetadataEdit
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * Writes a new capture time and position into a photo's own EXIF (SPEC §7.16 on servers without metadata editing, as
 * iOS `MetadataRewriter`): the file is uploaded again as a new version and the server reads the new values like those
 * of any photo. Only the metadata is rewritten; the picture is not encoded again. androidx ExifInterface writes JPEG,
 * PNG and WebP (not HEIC, which iOS can).
 */
object MetadataRewriter {
    private val WRITABLE = setOf("jpg", "jpeg", "png", "webp")
    private val EXIF_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.ROOT)
    private const val SECONDS_PER_HOUR = 3600
    private const val SECONDS_PER_MINUTE = 60

    fun canRewrite(fileName: String): Boolean = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT) in WRITABLE

    /** `2024:06:14 09:12:00` for a wall-clock time read as UTC (epoch seconds). */
    fun exifDate(localTime: Long): String = EXIF_DATE.format(LocalDateTime.ofEpochSecond(localTime, 0, ZoneOffset.UTC))

    /** `+02:00` / `-05:30` for an offset in seconds. */
    fun exifOffset(offset: Int): String {
        val sign = if (offset < 0) "-" else "+"
        val value = abs(offset)
        return String.format(
            Locale.ROOT,
            "%s%02d:%02d",
            sign,
            value / SECONDS_PER_HOUR,
            value % SECONDS_PER_HOUR / SECONDS_PER_MINUTE,
        )
    }

    /**
     * Writes [edit] into [file] in place: the wall-clock time ([MetadataEdit.localTime]) as `DateTimeOriginal`,
     * `DateTimeDigitized` and `DateTime` with the offset tags when the offset is known, and the GPS position or its
     * removal. Returns false when the format can't take it.
     */
    fun rewrite(file: File, edit: MetadataEdit): Boolean {
        if (!canRewrite(file.name)) return false
        return try {
            val exif = ExifInterface(file)
            edit.localTime?.takeIf { edit.changesDate }?.let { local ->
                val date = exifDate(local)
                exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, date)
                exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, date)
                exif.setAttribute(ExifInterface.TAG_DATETIME, date)
                val offset = edit.captureOffset?.let(::exifOffset)
                exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, offset)
                exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, offset)
                exif.setAttribute(ExifInterface.TAG_OFFSET_TIME, offset)
            }
            val latitude = edit.latitude
            val longitude = edit.longitude
            if (edit.removeLocation) {
                GPS_TAGS.forEach { exif.setAttribute(it, null) }
            } else if (latitude != null && longitude != null) {
                exif.setLatLong(latitude, longitude)
            }
            exif.saveAttributes()
            true
        } catch (_: IOException) {
            // Also files ExifInterface can't parse (broken markers): they are reported, not changed.
            false
        } catch (_: UnsupportedOperationException) {
            false
        }
    }

    /** What [file] says now (tests): `DateTimeOriginal`, `OffsetTimeOriginal` and the position. */
    fun read(file: File): Triple<String?, String?, DoubleArray?> {
        val exif = ExifInterface(file)
        return Triple(
            exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
            exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
            exif.latLong,
        )
    }

    private val GPS_TAGS = listOf(
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP,
    )
}
