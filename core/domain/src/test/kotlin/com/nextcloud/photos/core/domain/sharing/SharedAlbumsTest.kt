/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.sharing

import org.junit.Assert.assertEquals
import org.junit.Test

class SharedAlbumsTest {
    @Test
    fun ownerSuffixIsTakenOff() {
        assertEquals("Lisbon 2025", SharedAlbums.title("Lisbon 2025 (bob)", "bob"))
    }

    @Test
    fun onlyTheLastSuffixGoes() {
        assertEquals("Trip (with kids)", SharedAlbums.title("Trip (with kids) (anna.m)", "anna.m"))
    }

    @Test
    fun withoutAKnownOwnerAnyLastSuffixGoes() {
        assertEquals("Lisbon", SharedAlbums.title("Lisbon (bob)", null))
    }

    @Test
    fun anOwnerIdThatDoesNotMatchFallsBackToTheLastSuffix() {
        assertEquals("Lisbon", SharedAlbums.title("Lisbon (bob)", "anna"))
    }

    @Test
    fun aNameWithoutSuffixStays() {
        assertEquals("Lisbon", SharedAlbums.title("Lisbon", "bob"))
        assertEquals("(bob)", SharedAlbums.title("(bob)", "bob"))
    }
}
