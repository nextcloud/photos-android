/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * A photo or video on the server as duplicate protection compares it with a device file (SPEC §7.18.4).
 *
 * @param path below the user's files root ("/InstantUpload/Camera/IMG_1.jpg")
 * @param lastModified `d:getlastmodified` in seconds: the device file's modification time when the Files app (or this
 *   app) uploaded it, as both send it as `X-OC-MTime`
 * @param originalDateTime `nc:metadata-photos-original_date_time` in seconds: the EXIF capture time the server read
 *   (local time taken as UTC by Nextcloud), else the modification time; null until the server's metadata is generated
 * @param checksums `oc:checksums` as the server lists them ("SHA256:…", "MD5:…"); only clients that send `OC-Checksum`
 *   leave any
 * @param width pixel size as the server read it (`nc:metadata-photos-size`), when known
 */
data class ServerMediaFile(
    val fileId: Long,
    val path: String,
    val mimeType: String?,
    val size: Long,
    val etag: String? = null,
    val lastModified: Long? = null,
    val originalDateTime: Long? = null,
    val checksums: List<String> = emptyList(),
    val width: Int? = null,
    val height: Int? = null,
) {
    val name: String get() = path.substringAfterLast('/')

    val video: Boolean get() = mimeType?.startsWith("video/") == true
}
