/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.media

import org.junit.Assert.assertEquals
import org.junit.Test

class DurationTextTest {
    @Test
    fun formats() {
        assertEquals("0:00", DurationText.format(0))
        assertEquals("0:01", DurationText.format(500))
        assertEquals("0:07", DurationText.format(7_200))
        assertEquals("1:05", DurationText.format(65_000))
        assertEquals("12:34", DurationText.format(754_000))
        assertEquals("1:02:03", DurationText.format(3_723_000))
        assertEquals("0:00", DurationText.format(-5))
    }
}
