/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.domain.timeline.Grouping
import com.nextcloud.photos.core.domain.timeline.TimelineSections
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * Two days for keyboard tests: photos 1–5 on 2 June 2025, then 6 and 7 on 1 June. In three columns:
 * header, [1 2 3], [4 5], header, [6 7].
 */
object KeyboardTestData {
    val entries = (1L..7L).map { id ->
        val day = if (id <= 5) 2 else 1
        TimelineEntry(
            fileId = id,
            captureTime = ZonedDateTime.of(2025, 6, day, 12, 0, 0, 0, ZoneOffset.UTC).toEpochSecond() - id,
            kind = MediaKind.IMAGE,
            mimeType = "image/jpeg",
            etag = "e$id",
            width = 4000,
            height = 3000,
            favorite = id == 2L,
            isLivePhoto = false,
            blurHash = null,
        )
    }

    val items: List<GridItem> = TimelineSections.flatten(TimelineSections.group(entries, Grouping.DAY, ZoneOffset.UTC))
}
