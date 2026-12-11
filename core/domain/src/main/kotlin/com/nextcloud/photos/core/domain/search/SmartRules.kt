/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.search

import com.nextcloud.photos.core.model.SearchFilter
import com.nextcloud.photos.core.model.SmartCondition
import com.nextcloud.photos.core.model.SmartRule
import java.time.ZoneId

/** Searches saved as smart albums (SR-5, as iOS `SmartRule(AlbumFilters)`). */
object SmartRules {
    private const val MILLIS = 1000.0

    /**
     * The rule of the chips: any of each kind, all kinds together, what the search evaluates (SR-2). People, tags and
     * albums go by name, as iOS stores them; dates as instants of the days in [zone].
     */
    fun fromSearch(filters: List<SearchFilter>, zone: ZoneId): SmartRule {
        val groups = filters.groupBy { it::class }.values.map { chips ->
            val conditions = chips.map { condition(it, zone) }
            if (conditions.size ==
                1
            ) {
                SmartRule.Condition(conditions[0])
            } else {
                SmartRule.AnyOf(conditions.map(SmartRule::Condition))
            }
        }
        return SmartRule.All(groups)
    }

    private fun condition(filter: SearchFilter, zone: ZoneId): SmartCondition = when (filter) {
        is SearchFilter.Text -> SmartCondition.Text(filter.text)

        is SearchFilter.Place -> SmartCondition.Place(filter.name)

        is SearchFilter.Person -> SmartCondition.Person(filter.name)

        is SearchFilter.Tag -> SmartCondition.Tag(filter.name)

        is SearchFilter.Album -> SmartCondition.Album(filter.title)

        is SearchFilter.DateRange -> SmartCondition.DateRange(
            start = filter.start.atStartOfDay(zone).toInstant().toEpochMilli() / MILLIS,
            end = filter.endExclusive.atStartOfDay(zone).toInstant().toEpochMilli() / MILLIS,
        )

        SearchFilter.Favorites -> SmartCondition.Favorite

        SearchFilter.Videos -> SmartCondition.MediaType("video")

        SearchFilter.Photos -> SmartCondition.MediaType("photo")

        is SearchFilter.Rating -> SmartCondition.Rating(filter.stars)

        is SearchFilter.Camera -> SmartCondition.Camera(filter.name)

        is SearchFilter.Lens -> SmartCondition.Lens(filter.name)
    }
}
