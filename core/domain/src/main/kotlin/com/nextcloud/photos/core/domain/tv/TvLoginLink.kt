/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.tv

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * The QR code a TV shows to be signed in from the phone (SPEC §9, as iOS `TVSetup.isLoginPage`): the TV's Login Flow
 * v2 page, `https://cloud.example.com/index.php/login/v2/flow/<token>`, with the TV's name in the fragment
 * (`#tv=Living%20room%20TV`), which the server never sees.
 *
 * @param url the login page without the fragment: what the phone opens
 * @param deviceName the TV's name, when it gave one
 */
data class TvLoginLink(val url: String, val deviceName: String?) {
    /** The page for [loginName], who is proposed on the server's login form. */
    fun forUser(loginName: String): String = "$url?user=${URLEncoder.encode(loginName, Charsets.UTF_8.name())}"

    /**
     * Whether this is a login page of [serverUrl] (an account of the phone): the same scheme, host and port, below the
     * server's path, https for an https server, no user info. The phone opens nothing else.
     */
    fun belongsTo(serverUrl: String): Boolean {
        val page = parseUri(url) ?: return false
        val server = parseUri(serverUrl.trimEnd('/')) ?: return false
        val serverPath = server.rawPath.orEmpty().trimEnd('/')
        return page.scheme.equals(server.scheme, ignoreCase = true) &&
            page.host.equals(server.host, ignoreCase = true) &&
            port(page) == port(server) &&
            page.rawUserInfo == null &&
            page.rawPath.startsWith("$serverPath/")
    }

    companion object {
        private const val FRAGMENT = "tv="
        private val FLOW_PATH = Regex("^(/.*)?/login/v2/flow/[A-Za-z0-9]+$")
        private const val HTTPS_PORT = 443
        private const val HTTP_PORT = 80

        /** The QR code's text for a login page and the TV's name. */
        fun qrText(loginUrl: String, deviceName: String?): String = if (deviceName.isNullOrBlank()) {
            loginUrl
        } else {
            "$loginUrl#$FRAGMENT${URLEncoder.encode(deviceName, Charsets.UTF_8.name()).replace("+", "%20")}"
        }

        /** A scanned text that is a Login Flow v2 page, else null. */
        fun parse(text: String): TvLoginLink? {
            val uri = parseUri(text.trim())?.takeIf(::isFlowPage) ?: return null
            val name = uri.rawFragment?.takeIf { it.startsWith(FRAGMENT) }
                ?.let { URLDecoder.decode(it.removePrefix(FRAGMENT), Charsets.UTF_8.name()) }
                ?.takeIf { it.isNotBlank() }
            val base = text.trim().substringBefore('#')
            return TvLoginLink(base, name)
        }

        /** An http(s) Login Flow v2 page without user info or query. */
        private fun isFlowPage(uri: URI): Boolean {
            val scheme = uri.scheme?.lowercase()
            return (scheme == "https" || scheme == "http") &&
                !uri.host.isNullOrEmpty() &&
                uri.rawUserInfo == null &&
                uri.rawQuery == null &&
                FLOW_PATH.matches(uri.rawPath.orEmpty())
        }

        private fun parseUri(text: String): URI? = try {
            URI(text)
        } catch (_: URISyntaxException) {
            null
        }

        private fun port(uri: URI): Int = when {
            uri.port != -1 -> uri.port
            uri.scheme.equals("https", ignoreCase = true) -> HTTPS_PORT
            else -> HTTP_PORT
        }
    }
}
