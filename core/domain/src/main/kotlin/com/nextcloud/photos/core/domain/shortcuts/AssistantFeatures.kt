/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.shortcuts

import java.util.Locale

/** What "Open <feature> in Nextcloud Photos" can open besides an album (App Actions, SPEC §7.23). */
enum class AssistantFeature { SEARCH, ON_THIS_DAY, BACK_UP }

/**
 * The feature an assistant asks for by name (Google Assistant's `actions.intent.OPEN_APP_FEATURE` passes the words the
 * user said). The names are the app's own words in the user's language; case and blanks do not matter.
 */
object AssistantFeatures {
    fun match(
        text: String,
        names: Map<AssistantFeature, List<String>>,
        locale: Locale = Locale.getDefault(),
    ): AssistantFeature? {
        val wanted = normalized(text, locale)
        if (wanted.isEmpty()) return null
        return names.entries.firstOrNull { (_, words) -> words.any { normalized(it, locale) == wanted } }?.key
    }

    private fun normalized(text: String, locale: Locale) = text.trim().lowercase(locale).replace(BLANKS, " ")

    private val BLANKS = Regex("\\s+")
}
