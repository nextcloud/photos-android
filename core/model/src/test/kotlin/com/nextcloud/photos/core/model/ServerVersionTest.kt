/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerVersionTest {
    @Test
    fun parsesFullAndShortVersions() {
        assertEquals(ServerVersion(33, 0, 1), ServerVersion.parse("33.0.1.2"))
        assertEquals(ServerVersion(33, 0, 0), ServerVersion.parse("33"))
        assertEquals(ServerVersion(34, 1, 0), ServerVersion.parse(" 34.1 "))
    }

    @Test
    fun rejectsInvalidVersions() {
        assertNull(ServerVersion.parse(""))
        assertNull(ServerVersion.parse("33.x"))
        assertNull(ServerVersion.parse("-1"))
        assertNull(ServerVersion.parse("1.2.3.4.5"))
    }

    @Test
    fun comparesComponentWise() {
        assertTrue(ServerVersion(33, 0, 10) > ServerVersion(33, 0, 9))
        assertTrue(ServerVersion(32, 9, 9) < ServerVersion.MINIMUM)
        assertEquals("33.1.2", ServerVersion(33, 1, 2).toString())
    }
}
