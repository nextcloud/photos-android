/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.places

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.domain.places.GeoCoordinate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/** Looking up countries on the device (TG-3, as iOS `CountryLookup`): only after consent, cached by 0.1°, 40 a run. */
@RunWith(AndroidJUnit4::class)
class CountryLookupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val asked = mutableListOf<GeoCoordinate>()
    private val geocoder = object : ReverseGeocoder {
        override val available = true

        override suspend fun countryCode(coordinate: GeoCoordinate): String? {
            asked += coordinate
            return when {
                coordinate.latitude > 80 -> throw IOException("offline")
                coordinate.latitude < 0 -> null
                else -> "pt"
            }
        }
    }

    private fun lookup() = CountryLookup(context, geocoder, interval = 0)

    @Test
    fun nothingIsSentBeforeTheUserAllowsIt() = runTest {
        val lookup = lookup()
        assertFalse(lookup.allowed.value)
        assertEquals(0, lookup.lookUp(listOf(GeoCoordinate(38.72, -9.14))))
        assertTrue(asked.isEmpty())
    }

    @Test
    fun answersAreKeptByPositionAndNoneToo() = runTest {
        val lookup = lookup()
        lookup.allow()
        val lisbon = GeoCoordinate(38.72, -9.14)
        val sea = GeoCoordinate(-30.0, -20.0)
        assertEquals(2, lookup.lookUp(listOf(lisbon, GeoCoordinate(38.74, -9.11), sea)))
        assertEquals("PT", lookup.code(lisbon))
        assertNull(lookup.code(sea))
        assertEquals("", lookup.codes.value[CountryLookup.key(sea)])
        // Asked once; a new instance (the next start) remembers the answers and the consent.
        assertEquals(0, lookup.lookUp(listOf(lisbon, sea)))
        val again = lookup()
        assertTrue(again.allowed.value)
        assertEquals("PT", again.code(lisbon))
    }

    @Test
    fun failuresAreAskedAgainAndARunAsksAtMostForty() = runTest {
        val lookup = lookup()
        lookup.allow()
        val pole = GeoCoordinate(85.0, 10.0)
        assertEquals(0, lookup.lookUp(listOf(pole)))
        assertNull(lookup.codes.value[CountryLookup.key(pole)])
        val many = (0 until 50).map { GeoCoordinate(10.0 + it, 10.0) }
        asked.clear()
        lookup.lookUp(many)
        assertEquals(CountryLookup.MAXIMUM_PER_RUN, asked.size)
        assertEquals("38.7,-9.1", CountryLookup.key(GeoCoordinate(38.72, -9.14)))
    }
}
