/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.sharing

/**
 * Quick share of a selection (SPEC §7.6 SH-4, as photos-apple `SharingAPI.quickShare`): a new own album
 * "Shared on <date>" with the user's own photos and a public link. The name gets " (2)", " (3)" … when it is taken.
 */
object QuickShare {
    /** Photos are copied into the album this many at a time, as iOS. */
    const val PARALLEL_ADDS = 5

    /** How many names are tried when the server has albums this device does not know yet (405 on MKCOL). */
    const val MAX_NAME_ATTEMPTS = 20

    private const val FIRST_SUFFIX = 2

    /** [title], then "[title] (2)", "[title] (3)" and so on. */
    fun names(title: String): Sequence<String> =
        sequenceOf(title) + generateSequence(FIRST_SUFFIX) { it + 1 }.map { "$title ($it)" }

    /** The first of [names] not in [taken]. */
    fun albumName(title: String, taken: Set<String>): String = names(title).first { it !in taken }

    /**
     * An album name is a path segment on the server: a date written with slashes in some languages ("7/12/2026")
     * gets dashes instead.
     */
    fun safeTitle(title: String): String = title.replace('/', '-').replace('\\', '-').trim()
}
