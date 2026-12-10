/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.insights

import com.nextcloud.photos.core.domain.insights.InsightsFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/** How Insights says its values (as iOS). */
class InsightsLabelsTest {
    private val english = Locale.US

    @Test
    fun valuesAsPhotographersSayThem() {
        assertEquals("35 mm", InsightsLabels.focalLength(35.0, english))
        assertEquals("ƒ/2", InsightsLabels.aperture(2.0, english))
        assertEquals("ƒ/2.8", InsightsLabels.aperture(2.8, english))
        assertEquals("ƒ/0.95", InsightsLabels.aperture(0.95, english))
        assertEquals("ISO 400", InsightsLabels.iso(400.0, english))
        assertEquals("1/250 s", InsightsLabels.shutter(1.0 / 250, english))
        assertEquals("1/2 s", InsightsLabels.shutter(0.5, english))
        assertEquals("2 s", InsightsLabels.shutter(2.0, english))
        // Decimals in the user's language.
        assertEquals("ƒ/2,8", InsightsLabels.aperture(2.8, Locale.GERMANY))
    }

    @Test
    fun aBarsPhotosAreTitledByIt() {
        assertEquals("Nikon D700", InsightsLabels.title(InsightsFilter.Camera("Nikon D700"), english))
        assertEquals("ISO 100", InsightsLabels.title(InsightsFilter.Iso(100.0), english))
        assertNull(InsightsLabels.title(InsightsFilter.Keepers("50mm", null), english))
    }
}
