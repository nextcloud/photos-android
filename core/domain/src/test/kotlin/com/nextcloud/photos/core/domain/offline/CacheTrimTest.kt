/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheTrimTest {
    private val files = listOf(
        CachedFile("new", bytes = 40, lastUsed = 300),
        CachedFile("old", bytes = 40, lastUsed = 100),
        CachedFile("middle", bytes = 40, lastUsed = 200),
    )

    @Test
    fun nothingGoesWithinTheLimit() {
        assertTrue(CacheTrim.evictions(files, limit = 120).isEmpty())
    }

    @Test
    fun leastRecentlyUsedGoFirstUntilTheRestFits() {
        assertEquals(listOf("old"), CacheTrim.evictions(files, limit = 100))
        assertEquals(listOf("old", "middle"), CacheTrim.evictions(files, limit = 40))
    }

    @Test
    fun filesInUseStay() {
        assertEquals(listOf("middle"), CacheTrim.evictions(files, limit = 100, keep = setOf("old")))
    }

    @Test
    fun aLimitOfZeroEmptiesTheCache() {
        assertEquals(3, CacheTrim.evictions(files, limit = 0).size)
    }
}
