/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.albums

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlbumNamesTest {
    @Test
    fun namesAreCheckedLikeTheServer() {
        val others = listOf("Lisbon")
        assertEquals(AlbumNameError.EMPTY, albumNameError("  ", others))
        assertEquals(AlbumNameError.INVALID, albumNameError("a/b", others))
        assertEquals(AlbumNameError.INVALID, albumNameError("a\\b", others))
        assertEquals(AlbumNameError.EXISTS, albumNameError(" Lisbon ", others))
        assertNull(albumNameError("Lisbon 2", others))
        // The server compares names exactly.
        assertNull(albumNameError("lisbon", others))
    }
}
