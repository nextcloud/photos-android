/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import com.nextcloud.photos.core.domain.timeline.TimelineSection
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class HeaderLabelsTest {
    private val today = LocalDate.of(2026, 12, 4)
    private val labels = HeaderLabels({ today }, Locale.ENGLISH, HeaderLabels.Words("Today", "Yesterday"))

    @Test
    fun aSectionIsLabelledAsItWasGrouped() {
        val day = TimelineSection("2026-12-03", 2026, 12, today.minusDays(1), emptyList())
        val month = TimelineSection("2026-06", 2026, 6, null, emptyList())
        val year = TimelineSection("2025", 2025, null, null, emptyList())

        assertEquals("Yesterday", labels.label(day))
        // A month section while the column count already asks for days (right after a pinch): no crash.
        assertEquals("June 2026", labels.label(month))
        assertEquals("2025", labels.label(year))
    }
}
