/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.sharing

import java.net.URI
import java.net.URISyntaxException

/** A public album link taken apart (SH-6): the server it is on and the album's token. */
data class PublicAlbumLink(val serverUrl: String, val token: String) {
    /** The link as the Photos web app shows it. */
    val url: String get() = AlbumSharingRules.publicAlbumUrl(serverUrl, token)

    /** Plain http: the album and its photos would travel unencrypted, so the app asks first (as iOS). */
    val isUnencrypted: Boolean get() = AlbumSharingRules.isUnencrypted(serverUrl)

    /** The server's host for messages, `cloud.example.com`. */
    val host: String get() = runCatching { URI(serverUrl).host }.getOrNull() ?: serverUrl
}

/** Public album links (SH-6), as photos-apple `PublicAlbumAPI.parse` and `IncomingLink.resolveWebLink`. */
object PublicAlbumLinks {
    private const val APPS = "apps"
    private const val PHOTOS = "photos"
    private const val PUBLIC = "public"
    private const val INDEX_PHP = "index.php"
    private const val ROUTE_LENGTH = 3

    /**
     * `https://<host>[:port][/<server path>][/index.php]/apps/photos/public/<token>[/…][?…][#…]`, http too; the server
     * is everything before `/index.php` or `/apps`. Null for anything else, also for text around the link.
     */
    fun parse(link: String): PublicAlbumLink? {
        val uri = try {
            URI(link.trim())
        } catch (_: URISyntaxException) {
            null
        }
        val scheme = uri?.scheme?.lowercase()?.takeIf { it == "https" || it == "http" }
        val host = uri?.rawAuthority?.takeIf { it.isNotEmpty() && uri.host != null }
        if (scheme == null || host == null) return null
        val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }
        val index = segments.indices.firstOrNull { index ->
            segments.drop(index).take(ROUTE_LENGTH) == listOf(APPS, PHOTOS, PUBLIC)
        }
        val token = index?.let { segments.getOrNull(it + ROUTE_LENGTH) }?.takeIf { it.isNotEmpty() }
        if (index == null || token == null) return null
        val base = segments.take(index).let { if (it.lastOrNull() == INDEX_PHP) it.dropLast(1) else it }
        val path = if (base.isEmpty()) "" else "/" + base.joinToString("/")
        return PublicAlbumLink("$scheme://$host$path", decode(token))
    }

    private fun decode(segment: String): String = runCatching { URI("x:/$segment").path.removePrefix("/") }
        .getOrDefault(segment)
}
