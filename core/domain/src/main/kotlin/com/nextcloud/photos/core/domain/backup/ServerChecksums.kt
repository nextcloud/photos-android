/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import java.util.Locale

/**
 * The content hashes Nextcloud keeps in `oc:checksums` (from a client's `OC-Checksum` header) that backup can compare
 * with a device file (SPEC §7.18.4 layer 4), strongest first. [javaName] is the `MessageDigest` algorithm.
 */
enum class ChecksumAlgorithm(val serverName: String, val javaName: String) {
    SHA256("SHA256", "SHA-256"),
    SHA1("SHA1", "SHA-1"),
    MD5("MD5", "MD5"),
}

/** A hash of a server file: which algorithm and the hex value (lower case). */
data class ServerChecksum(val algorithm: ChecksumAlgorithm, val hex: String)

object ServerChecksums {
    /**
     * The strongest checksum of `oc:checksums` ("SHA1:ab… MD5:cd…", one entry per item) that backup can compute,
     * null when there is none (Adler-32 and unknown types are left out).
     */
    fun strongest(checksums: List<String>): ServerChecksum? {
        val known = checksums.mapNotNull { entry ->
            val type = entry.substringBefore(':', "").uppercase(Locale.ROOT).replace("-", "")
            val hex = entry.substringAfter(':', "").trim().lowercase(Locale.ROOT)
            ChecksumAlgorithm.entries.firstOrNull { it.serverName == type }
                ?.takeIf { hex.isNotEmpty() && hex.all { c -> c.isDigit() || c in 'a'..'f' } }
                ?.let { ServerChecksum(it, hex) }
        }
        return known.minByOrNull { it.algorithm.ordinal }
    }
}
