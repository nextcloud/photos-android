/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.places

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.index.IndexQuery
import com.nextcloud.photos.core.network.index.LibraryPhotoIndexService
import com.nextcloud.photos.core.network.sso.SsoAccounts
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Places (SPEC §7.8) against a real Nextcloud 33 with Photos from scripts/test-server.sh, which uploads geotagged
 * photos of Lisbon and Porto to /Photos/Places and runs the background job that names their places. Skipped unless
 * -Pphotos.testServer=<url> is given.
 */
@RunWith(AndroidJUnit4::class)
class PlaceServerIntegrationTest {
    private val serverUrl: String? = System.getProperty("photos.testServer")?.takeIf { it.isNotBlank() }
    private lateinit var service: LibraryPlaceService
    private lateinit var admin: ClientCredentials.Basic

    @Before
    fun setUp() {
        assumeTrue("No test server (-Pphotos.testServer)", serverUrl != null)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        service = LibraryPlaceService(NextcloudClientFactory(context, SsoAccounts(context)), CertificateTrust(context))
        admin = ClientCredentials.Basic(serverUrl!!, "admin", "admin", "admin")
    }

    @Test
    fun placesOfGeotaggedPhotosAreListedWithCountAndCover() = runTest {
        val places = service.places(admin).associateBy { it.name }

        val lisbon = places["Lisbon"]
        assertNotNull("Lisbon in ${places.keys}", lisbon)
        lisbon!!
        assertTrue(lisbon.itemCount >= 1)
        assertNotNull(lisbon.cover)
        assertTrue("Porto in ${places.keys}", "Porto" in places)
        // Nextcloud 33 has no countries (Photos extended API only).
        assertNull(lisbon.countryCode)
    }

    @Test
    fun placeNamesMatchThoseOfTheIndex() = runTest {
        // The map and a place's grid use the index (SPEC §7.8): its place names must be the server's.
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val clients = NextcloudClientFactory(context, SsoAccounts(context))
        val index = LibraryPhotoIndexService(clients, CertificateTrust(context))
        val photos = index.page(admin, "/Photos/Places", IMAGE_MIMES, IndexQuery.All, after = null, limit = PAGE).items
        val lisbon = photos.single { it.name == "lisbon.jpg" }
        assertEquals("Lisbon", lisbon.place)
        assertEquals(38.7223, lisbon.latitude!!, 1e-4)
        assertEquals(-9.1393, lisbon.longitude!!, 1e-4)
    }

    private companion object {
        const val PAGE = 50
        val IMAGE_MIMES = listOf("image/jpeg")
    }
}
