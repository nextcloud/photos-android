/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/**
 * A birthday from the user's Nextcloud Contacts (SPEC §7.9, as iOS §22.3 `ContactBirthday`), read-only.
 *
 * @param uid the card's UID (or its href when it has none)
 * @param name the formatted name (`FN`)
 * @param givenName the given name of `N`, when the card has one
 * @param year null when only the day is known
 */
data class ContactBirthday(
    val uid: String,
    val name: String,
    val givenName: String? = null,
    val nicknames: List<String> = emptyList(),
    val month: Int,
    val day: Int,
    val year: Int? = null,
)

/** A named person ([person], the server's name) with the birthday of the contact they are (as iOS). */
data class PersonBirthday(val person: String, val contact: ContactBirthday)
