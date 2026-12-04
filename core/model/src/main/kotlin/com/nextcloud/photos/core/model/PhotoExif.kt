/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * Camera details of a photo for the info pane (SPEC §7.4), from the server's EXIF. Every field is optional:
 * placeholders and absurd values are dropped while parsing.
 */
data class PhotoExif(
    /** Maker and model said once, for example "Nikon D700" or "iPhone 15 Pro". */
    val camera: String? = null,
    val lens: String? = null,
    /** Millimetres. */
    val focalLength: Double? = null,
    /** 35 mm equivalent the camera wrote, in millimetres. */
    val focalLength35: Int? = null,
    val fNumber: Double? = null,
    /** Seconds. */
    val exposureTime: Double? = null,
    val iso: Int? = null,
    /** Whether the flash fired; null when not recorded. */
    val flashFired: Boolean? = null,
    /** Offset of the capture time from UTC as written by the camera, for example "+02:00". */
    val offset: String? = null,
    /** `DateTimeOriginal`, the camera's wall-clock time, as that time in UTC (epoch seconds). */
    val localTime: Long? = null,
) {
    val isEmpty: Boolean get() = this == PhotoExif()
}
