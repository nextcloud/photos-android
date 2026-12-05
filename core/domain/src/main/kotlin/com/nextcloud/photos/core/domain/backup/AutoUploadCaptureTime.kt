/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * The time the date subfolders of a backed-up file are chosen by, as the Files app's
 * `SyncFolderHelper.calculateLastModificationTime`: the EXIF `DateTime` of JPEG and TIFF photos (read in the device's
 * time zone), otherwise the file's modification time (SPEC §7.18.2).
 */
object AutoUploadCaptureTime {
    private const val EXIF_PATTERN = "yyyy:MM:dd HH:mm:ss"
    private val exifTypes = setOf("jpg", "jpeg", "jpe", "tif", "tiff")

    /**
     * @param exifDateTime the EXIF `DateTime` tag (0x0132) as written, "2019:10:01 08:30:28"; null when missing
     * @param lastModified the file's modification time in milliseconds
     */
    fun of(
        fileName: String,
        exifDateTime: String?,
        lastModified: Long,
        zone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.getDefault(),
    ): Long {
        if (!readsExif(fileName) || exifDateTime.isNullOrBlank()) return lastModified
        val format = SimpleDateFormat(EXIF_PATTERN, locale).apply { timeZone = zone }
        return format.parse(exifDateTime, ParsePosition(0))?.time ?: lastModified
    }

    /** Files looks at EXIF only for the JPEG and TIFF types (by name). */
    fun readsExif(fileName: String): Boolean = fileName.substringAfterLast('.', "").lowercase() in exifTypes
}
