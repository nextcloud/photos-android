/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.channel

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Links into the TV app from its home-screen channel (SPEC §9, as iOS `TVRoute`): `nc-photos-tv://memories/<id>`
 * opens a memory, `…/play` plays it as a slideshow.
 */
data class TvLink(val memoryId: String, val play: Boolean) {
    val uri: String
        get() = "$SCHEME://$HOST/${URLEncoder.encode(memoryId, Charsets.UTF_8.name())}" + if (play) "/$PLAY" else ""

    companion object {
        const val SCHEME = "nc-photos-tv"
        private const val HOST = "memories"
        private const val PLAY = "play"

        fun parse(uri: String?): TvLink? {
            val rest = uri?.removePrefix("$SCHEME://$HOST/")?.takeIf { it != uri } ?: return null
            val parts = rest.split('/')
            val id = parts.first().takeIf { it.isNotEmpty() } ?: return null
            val play = when {
                parts.size == 1 -> false
                parts.size == 2 && parts[1] == PLAY -> true
                else -> return null
            }
            return TvLink(URLDecoder.decode(id, Charsets.UTF_8.name()), play)
        }
    }
}
