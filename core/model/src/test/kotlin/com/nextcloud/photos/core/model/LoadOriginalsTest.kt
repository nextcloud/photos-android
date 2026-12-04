/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadOriginalsTest {
    @Test
    fun wifiOnlyOnUnmeteredNetworks() {
        assertTrue(LoadOriginals.WIFI.automatic(metered = false))
        assertFalse(LoadOriginals.WIFI.automatic(metered = true))
    }

    @Test
    fun alwaysAndNever() {
        assertTrue(LoadOriginals.ALWAYS.automatic(metered = true))
        assertTrue(LoadOriginals.ALWAYS.automatic(metered = false))
        assertFalse(LoadOriginals.NEVER.automatic(metered = false))
        assertFalse(LoadOriginals.NEVER.automatic(metered = true))
    }

    @Test
    fun offByDefault() {
        // Without the setting the viewer stays with the previews; "Show original" still loads one on request.
        assertEquals(LoadOriginals.NEVER, AppSettings().loadOriginals)
    }
}
