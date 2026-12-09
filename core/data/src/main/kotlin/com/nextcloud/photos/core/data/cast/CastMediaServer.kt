/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/** What the phone's server answers for one request: the server's status, headers and body. */
class CastResponse(val status: Int, val headers: Map<String, String>, val body: InputStream?) : Closeable {
    override fun close() {
        body?.close()
    }
}

/** A photo's preview or a video on the Nextcloud server, read with the account's credentials. */
fun interface CastSource {
    /** Opens it, passing the TV's `Range` header on (videos seek with it). */
    suspend fun open(range: String?): CastResponse
}

/** Makes a [CastSource] reachable for the TV. */
interface CastPublisher {
    /**
     * Makes [source] reachable for [device] only and returns its URL, or null when the phone has no address in the
     * device's network.
     */
    fun publish(source: CastSource, device: InetAddress?): String?

    /** Forgets everything published and stops listening. */
    fun stop()
}

/**
 * The phone's own small HTTP server for Chromecast (SPEC §7.2). The Default Media Receiver loads plain URLs and cannot
 * send the Nextcloud credentials, so the phone serves what the TV shows: it reads the preview or the video from the
 * server with the account's client and passes it on.
 *
 * - It runs only while something is cast, on the address of the network the TV is in, and answers only the TV's
 *   address ([publish]'s device); others get 403.
 * - Each published photo or video has its own random, unguessable path (128 bits); only the last [KEPT] are kept.
 * - Only GET and HEAD; nothing is written or cached on the phone, and no link is created on the Nextcloud server.
 *
 * Plain HTTP within the local network: a device in the same network that can watch the traffic could see what the TV
 * is shown, as with any Chromecast media on a local network.
 */
@Singleton
class CastMediaServer internal constructor(
    private val localAddress: (device: InetAddress?) -> InetAddress?,
    private val random: SecureRandom,
) : CastPublisher {
    @Inject constructor() : this(::addressTowards, SecureRandom())

    private val lock = Any()
    private var socket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    private val published = LinkedHashMap<String, CastSource>()
    private var allowed: InetAddress? = null

    override fun publish(source: CastSource, device: InetAddress?): String? {
        val host = localAddress(device) ?: return null
        synchronized(lock) {
            val server = socket?.takeIf { it.inetAddress == host } ?: restart(host)
            val key = newKey()
            published[key] = source
            while (published.size > KEPT) published.remove(published.keys.first())
            allowed = device
            return "http://${urlHost(host)}:${server.localPort}/$key"
        }
    }

    override fun stop() {
        synchronized(lock) {
            stopLocked()
            published.clear()
            allowed = null
        }
    }

    private fun stopLocked() {
        runCatching { socket?.close() }
        socket = null
        scope?.cancel()
        scope = null
    }

    private fun restart(host: InetAddress): ServerSocket {
        stopLocked()
        val server = ServerSocket(0, BACKLOG, host)
        val serverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        socket = server
        scope = serverScope
        serverScope.launch {
            while (isActive) {
                val client = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                launch {
                    // The TV closes connections whenever it seeks or moves on; that ends only this answer.
                    try {
                        client.use { serve(it) }
                    } catch (_: IOException) {
                        Unit
                    }
                }
            }
        }
        return server
    }

    private fun newKey(): String {
        val bytes = ByteArray(KEY_BYTES)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private suspend fun serve(client: Socket) {
        client.soTimeout = READ_TIMEOUT_MS
        val request = readRequest(BufferedInputStream(client.getInputStream())) ?: return
        val out = BufferedOutputStream(client.getOutputStream())
        val key = request.path.removePrefix("/").substringBefore('?')
        val (forbidden, source) = synchronized(lock) {
            (allowed != null && client.inetAddress != allowed) to published[key]
        }
        when {
            forbidden -> out.status(FORBIDDEN)

            request.method != GET && request.method != HEAD -> out.status(METHOD_NOT_ALLOWED)

            source == null -> out.status(NOT_FOUND)

            else -> {
                val response = try {
                    source.open(request.headers[RANGE])
                } catch (_: IOException) {
                    return out.status(BAD_GATEWAY)
                }
                response.use { out.respond(it, body = request.method == GET) }
            }
        }
    }

    private class Request(val method: String, val path: String, val headers: Map<String, String>)

    /** The request line and headers; null for anything that isn't HTTP. */
    private fun readRequest(input: InputStream): Request? {
        val parts = input.readLine()?.split(' ')?.takeIf { it.size == REQUEST_LINE_PARTS && it[2].startsWith("HTTP/") }
        val headers = parts?.let { readHeaders(input) }
        return if (parts != null && headers != null) Request(parts[0], parts[1], headers) else null
    }

    /** The headers up to the empty line, names in lower case; null when they don't end. */
    private fun readHeaders(input: InputStream): Map<String, String>? {
        val headers = mutableMapOf<String, String>()
        repeat(MAX_HEADERS) {
            val line = input.readLine() ?: return null
            if (line.isEmpty()) return headers
            val colon = line.indexOf(':')
            if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        return null
    }

    /** One header line, at most [MAX_LINE] bytes; null at the end of the stream or for longer lines. */
    private fun InputStream.readLine(): String? {
        val line = StringBuilder()
        while (line.length <= MAX_LINE) {
            when (val byte = read()) {
                -1 -> return null
                '\n'.code -> return line.toString().removeSuffix("\r")
                else -> line.append(byte.toChar())
            }
        }
        return null
    }

    private fun OutputStream.status(status: Int) {
        writeHead(status, mapOf(CONTENT_LENGTH to "0"))
        flush()
    }

    private fun OutputStream.respond(response: CastResponse, body: Boolean) {
        val headers = response.headers.filterKeys { it.lowercase() in PASSED_HEADERS }
        writeHead(response.status, headers)
        if (body) response.body?.copyTo(this)
        flush()
    }

    private fun OutputStream.writeHead(status: Int, headers: Map<String, String>) {
        val head = buildString {
            append("HTTP/1.1 $status ${reason(status)}\r\n")
            headers.forEach { (name, value) -> append("$name: $value\r\n") }
            // The receiver is a web page; it may read the media with fetch.
            append("Access-Control-Allow-Origin: *\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        write(head.toByteArray(Charsets.ISO_8859_1))
    }

    private fun reason(status: Int) = when (status) {
        OK -> "OK"
        PARTIAL_CONTENT -> "Partial Content"
        FORBIDDEN -> "Forbidden"
        NOT_FOUND -> "Not Found"
        METHOD_NOT_ALLOWED -> "Method Not Allowed"
        RANGE_NOT_SATISFIABLE -> "Range Not Satisfiable"
        BAD_GATEWAY -> "Bad Gateway"
        else -> "Status"
    }

    internal companion object {
        /** The photo shown and the one before, which the TV may still be loading. */
        const val KEPT = 2
        const val KEY_BYTES = 16
        const val BACKLOG = 8
        const val READ_TIMEOUT_MS = 30_000
        const val MAX_LINE = 8_192
        const val MAX_HEADERS = 100
        const val REQUEST_LINE_PARTS = 3
        const val GET = "GET"
        const val HEAD = "HEAD"
        const val RANGE = "range"
        const val CONTENT_LENGTH = "Content-Length"
        const val OK = 200
        const val PARTIAL_CONTENT = 206
        const val FORBIDDEN = 403
        const val NOT_FOUND = 404
        const val METHOD_NOT_ALLOWED = 405
        const val RANGE_NOT_SATISFIABLE = 416
        const val BAD_GATEWAY = 502

        /** What the server's answer keeps: what the TV needs to show it and to seek. */
        val PASSED_HEADERS = setOf("content-type", "content-length", "content-range", "accept-ranges")

        /** Any port: a connected UDP socket sends nothing, it only picks the route. */
        private const val ROUTE_PORT = 9

        /** The phone's address in the network of [device] (the TV), else its first local network address. */
        fun addressTowards(device: InetAddress?): InetAddress? {
            val routed = device?.let {
                runCatching {
                    DatagramSocket().use { socket ->
                        socket.connect(it, ROUTE_PORT)
                        socket.localAddress.takeUnless { address -> address.isAnyLocalAddress }
                    }
                }.getOrNull()
            }
            return routed ?: siteLocalAddress()
        }

        private fun siteLocalAddress(): InetAddress? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
        }.getOrNull()

        fun urlHost(address: InetAddress): String = if (address is Inet6Address) {
            "[${address.hostAddress?.substringBefore(
                '%',
            )}]"
        } else {
            address.hostAddress.orEmpty()
        }
    }
}
