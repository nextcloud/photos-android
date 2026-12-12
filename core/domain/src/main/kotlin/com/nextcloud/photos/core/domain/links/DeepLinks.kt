/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.links

import com.nextcloud.photos.core.domain.sharing.PublicAlbumLink
import com.nextcloud.photos.core.domain.sharing.PublicAlbumLinks
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import java.io.ByteArrayOutputStream
import java.net.URI
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** What a `nc-photos://` link opens (SPEC §4.6, the routes of iOS §4.8). */
sealed interface DeepLink {
    /** The app as it is (a link with only an account, or `nc-photos://`). */
    data object Library : DeepLink

    /** `photo/<fileId>` */
    data class Photo(val fileId: Long) : DeepLink

    /** `album/<name>`, or `album/shared/<name>` for an album another user shared ([shared]). */
    data class Album(val name: String, val shared: Boolean = false) : DeepLink

    /** `person/<id>` */
    data class Person(val id: String) : DeepLink

    /** `place/<id>` */
    data class Place(val id: String) : DeepLink

    /** `memory/<id>`: a memory by its id (`years-3`, `trip-<epoch second>`, `recap-2025`, ME-1…ME-3). */
    data class Memory(val id: String) : DeepLink

    /** `onthisday/<yyyy-MM-dd>`: On this day of that date (ME-1); without a date, today's. */
    data class OnThisDay(val date: LocalDate? = null) : DeepLink

    /** `search?q=<text>` */
    data class Search(val query: String) : DeepLink
}

/** A link from outside with what it means on this device (as iOS `IncomingLink`). */
sealed interface IncomingLink {
    /** Open [link] in the account shown. */
    data class Open(val link: DeepLink) : IncomingLink

    /** [link] belongs to another logged-in account: the app asks before it switches. */
    data class SwitchAccount(val account: AccountId, val link: DeepLink) : IncomingLink

    /** No account on this device matches; [label] names the one the link asks for (`user@host`). */
    data class UnknownAccount(val label: String) : IncomingLink

    /** A public album's web link (SH-6): it opens without an account, after the user saw where it leads. */
    data class PublicAlbum(val link: PublicAlbumLink) : IncomingLink
}

/**
 * `nc-photos://` links (SPEC §4.6): `nc-photos://<route>` for the account shown, and
 * `nc-photos://<user>@<host>[:port][/<server path>]/<route>` for one account (as iOS: the account id cannot be a URL
 * host, so the user and server of the account stand in front of the route). Widgets, notifications, shortcuts, Wear OS
 * and the TV make them with [url]; [resolve] reads them back.
 */
object DeepLinks {
    const val SCHEME = "nc-photos"
    private const val PREFIX = "$SCHEME://"
    private const val NO_PORT = -1
    private const val HEX = 16
    private const val BYTE_MASK = 0xFF
    private const val HEX_DIGITS = "0123456789ABCDEF"
    private const val NIBBLE = 4
    private const val LOW_NIBBLE = 0x0F

    /** The link of [link], for [account] when given (else for whichever account the app shows). */
    fun url(link: DeepLink, account: Account? = null): String {
        val route = routeSegments(link)
        val query = (link as? DeepLink.Search)?.let { "?q=" + encode(it.query) }.orEmpty()
        if (account == null) return PREFIX + route.joinToString("/", transform = ::encode) + query
        val server = serverOf(account) ?: return PREFIX + route.joinToString("/", transform = ::encode) + query
        val segments = (server.path + route).joinToString("/", transform = ::encode)
        val path = if (segments.isEmpty()) "" else "/$segments"
        return PREFIX + encode(account.userId) + "@" + server.name + path + query
    }

    /**
     * What [url] means here: a route for the account shown ([current]), for another of [accounts], or for an account
     * that is not logged in; or a public album's web link (`…/apps/photos/public/<token>`, SH-6). Null for anything
     * else.
     */
    fun resolve(url: String, accounts: List<Account>, current: AccountId?): IncomingLink? =
        PublicAlbumLinks.parse(url)?.let(IncomingLink::PublicAlbum) ?: resolveAppLink(url, accounts, current)

    private fun resolveAppLink(url: String, accounts: List<Account>, current: AccountId?): IncomingLink? {
        val parsed = parse(url) ?: return null
        val user = parsed.user ?: return route(parsed.segments, parsed.query)?.let(IncomingLink::Open)
        val host = parsed.host.orEmpty()
        val account = accounts.mapNotNull { account -> serverOf(account)?.let { account to it } }
            .filter { (account, server) ->
                (account.userId == user || account.loginName == user) && server.name == host &&
                    parsed.segments.take(server.path.size) == server.path
            }
            .maxByOrNull { (_, server) -> server.path.size }
            ?: return IncomingLink.UnknownAccount("$user@$host")
        return route(parsed.segments.drop(account.second.path.size), parsed.query)?.let { link ->
            if (account.first.id == current) {
                IncomingLink.Open(link)
            } else {
                IncomingLink.SwitchAccount(account.first.id, link)
            }
        }
    }

    /** A route from its decoded path segments, `["photo", "42"]`; an empty route is the app itself. */
    fun route(segments: List<String>, query: Map<String, String> = emptyMap()): DeepLink? {
        val head = segments.firstOrNull()?.lowercase() ?: return DeepLink.Library
        val rest = segments.drop(1)
        val joined = rest.joinToString("/")
        return when (head) {
            "photo" -> rest.singleOrNull()?.toLongOrNull()?.takeIf { it > 0 }?.let(DeepLink::Photo)
            "album" -> album(rest)
            "person" -> joined.takeIf { it.isNotEmpty() }?.let(DeepLink::Person)
            "place" -> joined.takeIf { it.isNotEmpty() }?.let(DeepLink::Place)
            "memory" -> joined.takeIf { it.isNotEmpty() }?.let(DeepLink::Memory)
            "onthisday" -> onThisDay(rest)
            "search" -> DeepLink.Search(query["q"] ?: joined)
            else -> null
        }
    }

    private fun album(rest: List<String>): DeepLink? = when {
        rest.isEmpty() -> null
        rest.size > 1 && rest.first() == "shared" -> DeepLink.Album(rest.drop(1).joinToString("/"), shared = true)
        else -> rest.joinToString("/").takeIf { it.isNotEmpty() }?.let { DeepLink.Album(it) }
    }

    private fun onThisDay(rest: List<String>): DeepLink? = when (rest.size) {
        0 -> DeepLink.OnThisDay()

        1 -> try {
            DeepLink.OnThisDay(LocalDate.parse(rest.single()))
        } catch (_: DateTimeParseException) {
            null
        }

        else -> null
    }

    private fun routeSegments(link: DeepLink): List<String> = when (link) {
        DeepLink.Library -> emptyList()
        is DeepLink.Photo -> listOf("photo", link.fileId.toString())
        is DeepLink.Album -> if (link.shared) listOf("album", "shared", link.name) else listOf("album", link.name)
        is DeepLink.Person -> listOf("person", link.id)
        is DeepLink.Place -> listOf("place", link.id)
        is DeepLink.Memory -> listOf("memory", link.id)
        is DeepLink.OnThisDay -> listOfNotNull("onthisday", link.date?.toString())
        is DeepLink.Search -> listOf("search")
    }

    /** A link taken apart: the account's user and server when it names one, the decoded segments and the query. */
    private data class Parsed(
        val user: String?,
        val host: String?,
        val segments: List<String>,
        val query: Map<String, String>,
    )

    private fun parse(url: String): Parsed? {
        if (!url.startsWith(PREFIX, ignoreCase = true)) return null
        val rest = url.substring(PREFIX.length).substringBefore('#')
        val query = rest.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.associate { pair ->
            decode(pair.substringBefore('=')) to decode(pair.substringAfter('=', ""))
        }
        val withoutQuery = rest.substringBefore('?')
        val authority = withoutQuery.substringBefore('/')
        val path = withoutQuery.substringAfter('/', "").split('/').filter { it.isNotEmpty() }.map(::decode)
        val at = authority.lastIndexOf('@')
        return if (at >= 0) {
            Parsed(decode(authority.substring(0, at)), authority.substring(at + 1).lowercase(), path, query)
        } else {
            Parsed(null, null, listOfNotNull(authority.takeIf { it.isNotEmpty() }?.let(::decode)) + path, query)
        }
    }

    /** An account's server as a link names it: host and port, lower-cased, and the server's path segments. */
    private data class Server(val name: String, val path: List<String>)

    private fun serverOf(account: Account): Server? {
        val uri = runCatching { URI(account.serverUrl) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val name = if (uri.port == NO_PORT) host else "$host:${uri.port}"
        return Server(name, uri.path.orEmpty().split('/').filter { it.isNotEmpty() })
    }

    /** Percent-encodes everything but the unreserved characters of RFC 3986, so "/" in a name stays in the name. */
    private fun encode(value: String): String = buildString {
        for (byte in value.encodeToByteArray()) {
            val char = (byte.toInt() and BYTE_MASK).toChar()
            if ((char.isLetterOrDigit() && char.code < BYTE_LIMIT) || char in "-._~") {
                append(char)
            } else {
                append('%')
                append(HEX_DIGITS[(byte.toInt() shr NIBBLE) and LOW_NIBBLE])
                append(HEX_DIGITS[byte.toInt() and LOW_NIBBLE])
            }
        }
    }

    private const val BYTE_LIMIT = 0x80
    private const val ESCAPE_LENGTH = 3

    private fun decode(value: String): String {
        if ('%' !in value) return value
        val bytes = ByteArrayOutputStream()
        var index = 0
        while (index < value.length) {
            val char = value[index]
            val escaped = if (char == '%' && index + ESCAPE_LENGTH <= value.length) {
                value.substring(index + 1, index + ESCAPE_LENGTH).toIntOrNull(HEX)
            } else {
                null
            }
            if (escaped != null) {
                bytes.write(escaped)
                index += ESCAPE_LENGTH
            } else {
                bytes.write(char.toString().encodeToByteArray())
                index++
            }
        }
        return bytes.toString(Charsets.UTF_8.name())
    }
}
