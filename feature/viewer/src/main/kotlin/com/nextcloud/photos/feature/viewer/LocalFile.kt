/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

/** A photo or video on the device that another app opened with this app (SPEC §7.24 "Open with"). */
data class LocalFile(val uri: String, val name: String, val mimeType: String) {
    val isVideo: Boolean get() = mimeType.startsWith("video/")
}
