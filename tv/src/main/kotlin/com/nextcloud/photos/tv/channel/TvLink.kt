/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.channel

import android.net.Uri

/**
 * Links into the TV app from the home screen (SPEC §9, as iOS `TVRoute`): the channel's memories
 * (`nc-photos-tv://memories/<id>` opens one, `…/play` plays it) and the Watch Next row's "continue" cards
 * (`…/memories/<id>/play?from=<file id>`, `…/albums/<id>/play?from=<file id>` and `…/videos/<file id>?at=<ms>`).
 */
sealed interface TvLink {
    val uri: String

    /** A memory: its grid, or its slideshow from [from] (a file id) or the first photo. */
    data class Memory(val memoryId: String, val play: Boolean, val from: Long? = null) : TvLink {
        override val uri: String
            get() = "$SCHEME://$MEMORIES/${Uri.encode(memoryId)}" + (if (play) "/$PLAY" else "") + fromQuery(from)
    }

    /** An album's slideshow from [from] or the first photo. */
    data class Album(val albumId: Long, val from: Long? = null) : TvLink {
        override val uri: String get() = "$SCHEME://$ALBUMS/$albumId/$PLAY" + fromQuery(from)
    }

    /** A video from [atMillis]. */
    data class Video(val fileId: Long, val atMillis: Long) : TvLink {
        override val uri: String get() = "$SCHEME://$VIDEOS/$fileId?$AT=$atMillis"
    }

    companion object {
        const val SCHEME = "nc-photos-tv"
        private const val MEMORIES = "memories"
        private const val ALBUMS = "albums"
        private const val VIDEOS = "videos"
        private const val PLAY = "play"
        private const val FROM = "from"
        private const val AT = "at"

        private fun fromQuery(from: Long?) = from?.let { "?$FROM=$it" }.orEmpty()

        fun parse(text: String?): TvLink? {
            val uri = text?.let(Uri::parse)?.takeIf { it.scheme == SCHEME } ?: return null
            val from = uri.getQueryParameter(FROM)
            if (from != null && from.toLongOrNull() == null) return null
            return when (uri.host) {
                MEMORIES -> memory(uri.pathSegments, from?.toLongOrNull())

                ALBUMS -> album(uri.pathSegments, from?.toLongOrNull())

                VIDEOS -> uri.pathSegments.singleOrNull()?.toLongOrNull()?.let { id ->
                    Video(id, uri.getQueryParameter(AT)?.toLongOrNull()?.coerceAtLeast(0) ?: 0)
                }

                else -> null
            }
        }

        private fun memory(parts: List<String>, from: Long?): Memory? {
            val id = parts.firstOrNull()?.takeIf { it.isNotEmpty() } ?: return null
            return when {
                parts.size == 1 -> Memory(id, play = false)
                parts.size == 2 && parts[1] == PLAY -> Memory(id, play = true, from = from)
                else -> null
            }
        }

        private fun album(parts: List<String>, from: Long?): Album? =
            parts.takeIf { it.size == 2 && it[1] == PLAY }?.first()?.toLongOrNull()?.let { Album(it, from) }
    }
}
