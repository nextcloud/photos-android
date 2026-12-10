/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import com.nextcloud.photos.core.model.CullingFilter
import com.nextcloud.photos.core.model.CullingTags

/**
 * The condition on `media.file_id` that keeps the photos of a [CullingFilter] (SPEC §7.8, as iOS
 * `CullingStore.condition`): the same rules as [CullingFilter.matches] (Pick wins over Rejected, the highest rating
 * counts), over the copied tag memberships. Names compare in any case, as the server reuses "pick" for "Pick".
 */
internal object CullingSql {
    /** The condition, its arguments added to [args]; null for [CullingFilter.All]. */
    fun condition(filter: CullingFilter, args: MutableList<Any>): String? = when (filter) {
        CullingFilter.All -> null

        CullingFilter.Picks -> inside(listOf(CullingTags.PICK), args)

        CullingFilter.Rejected ->
            "(${inside(listOf(CullingTags.REJECTED), args)} AND ${outside(listOf(CullingTags.PICK), args)})"

        CullingFilter.Unflagged -> outside(listOf(CullingTags.PICK, CullingTags.REJECTED), args)

        CullingFilter.NotRejected ->
            "(${outside(listOf(CullingTags.REJECTED), args)} OR ${inside(listOf(CullingTags.PICK), args)})"

        is CullingFilter.Rating ->
            inside(CullingTags.ratingNames.drop(filter.atLeast.coerceIn(1, CullingTags.MAX_RATING) - 1), args)

        CullingFilter.Unrated -> outside(CullingTags.ratingNames, args)
    }

    private fun inside(names: List<String>, args: MutableList<Any>) = "media.file_id IN (${files(names, args)})"

    private fun outside(names: List<String>, args: MutableList<Any>) = "media.file_id NOT IN (${files(names, args)})"

    private fun files(names: List<String>, args: MutableList<Any>): String {
        args.addAll(names)
        val marks = names.joinToString(",") { "?" }
        return "SELECT mt.file_id FROM media_tag mt JOIN tag t ON t.id = mt.tag_id " +
            "WHERE t.name COLLATE NOCASE IN ($marks)"
    }
}
