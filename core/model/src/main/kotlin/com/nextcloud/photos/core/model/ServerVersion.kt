/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * A Nextcloud server version such as 33.0.1. Compared component by component; missing components count as 0.
 */
data class ServerVersion(val major: Int, val minor: Int = 0, val patch: Int = 0) : Comparable<ServerVersion> {

    override fun compareTo(other: ServerVersion): Int = compareValuesBy(this, other, {
        it.major
    }, { it.minor }, { it.patch })

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        /** The oldest server the app supports (SPEC §2). */
        val MINIMUM = ServerVersion(major = 33)

        /** Parses "33", "33.0.1" or "33.0.1.2" (the fourth component is ignored). Returns null for anything else. */
        fun parse(value: String): ServerVersion? {
            val parts = value.trim().split('.')
            if (parts.isEmpty() || parts.size > MAX_COMPONENTS) return null
            val numbers = parts.map { it.toIntOrNull()?.takeIf { number -> number >= 0 } ?: return null }
            return ServerVersion(
                major = numbers[0],
                minor = numbers.getOrElse(1) { 0 },
                patch = numbers.getOrElse(2) { 0 },
            )
        }

        private const val MAX_COMPONENTS = 4
    }
}
