/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.sharing

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickShareTest {
    @Test
    fun theTitleWhenItIsFree() {
        assertEquals("Shared on 7 Dec 2026", QuickShare.albumName("Shared on 7 Dec 2026", setOf("Lisbon")))
    }

    @Test
    fun aSuffixFromTwoWhenTheNameIsTaken() {
        val title = "Shared on 7 Dec 2026"
        assertEquals("$title (2)", QuickShare.albumName(title, setOf(title)))
        assertEquals("$title (4)", QuickShare.albumName(title, setOf(title, "$title (2)", "$title (3)")))
    }

    @Test
    fun namesCountUp() {
        assertEquals(listOf("A", "A (2)", "A (3)"), QuickShare.names("A").take(3).toList())
    }

    @Test
    fun slashesOfADateBecomeDashes() {
        assertEquals("Shared on 7-12-2026", QuickShare.safeTitle(" Shared on 7/12/2026 "))
        assertEquals("Shared on 7-12-2026", QuickShare.safeTitle("Shared on 7\\12\\2026"))
    }
}
