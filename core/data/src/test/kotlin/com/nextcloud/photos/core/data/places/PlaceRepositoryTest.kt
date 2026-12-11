/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.places

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.MapArea
import com.nextcloud.photos.core.model.MapSelection
import com.nextcloud.photos.core.model.Place
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.places.RemotePlace
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakePlaceService
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Places and the map's photos (SPEC §7.8): the server's list kept for offline, else the index's place names. */
@RunWith(AndroidJUnit4::class)
class PlaceRepositoryTest {
    private val service = FakePlaceService()
    private val accounts = FakeAccountRepository()
    private val serverFeatures = MutableStateFlow(ServerFeatures("33.0.0", places = true))
    private val features = object : ServerFeaturesRepository {
        override fun observe(id: AccountId): Flow<ServerFeatures?> = serverFeatures

        override suspend fun refresh(account: Account, force: Boolean): Result<ServerFeatures> =
            Result.success(serverFeatures.value)
    }
    private lateinit var databases: LibraryDatabases
    private lateinit var places: PlaceRepository
    private lateinit var library: LibraryRepository
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        places = PlaceRepository(databases, AccountCredentialsProvider(accounts), service, features)
        library = LibraryRepository(databases)
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        // The index: two photos in Lisbon (one with a country), one in Porto, one without a place, one at 0, 0.
        databases.get(account.id).mediaDao().upsert(
            listOf(
                located(1, 38.72, -9.14, "Lisbon", time = 100),
                located(2, 38.73, -9.13, "Lisbon", time = 300, country = "PT"),
                located(3, 41.15, -8.63, "Porto", time = 200),
                remotePhoto(4).toEntityForTest(),
                located(5, 0.0, 0.0, null, time = 400),
            ),
        )
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private fun located(id: Long, lat: Double, lon: Double, place: String?, time: Long, country: String? = null) =
        remotePhoto(id, time = time).copy(latitude = lat, longitude = lon, place = place, placeCountry = country)
            .toEntityForTest()

    /** The viewer's "Then and now": the photos within 100 m of one photo, when they span two years. */
    @Test
    fun thenAndNowSpotAroundAPhoto() = runTest {
        val year = 365L * 24 * 3600
        databases.get(account.id).mediaDao().upsert(
            listOf(
                located(10, 48.8584, 2.2945, "Paris", time = 10 * year),
                located(11, 48.8590, 2.2945, "Paris", time = 20 * year),
                located(12, 48.8700, 2.2945, "Paris", time = 30 * year),
            ),
        )

        val spot = places.thenAndNowSpot(account.id, 10)!!
        assertEquals(listOf(10L, 11L), spot.years.flatMap { it.items }.sorted())
        assertEquals(10L, spot.years.first().items.first())
        // Only one year near Lisbon's photos, none without a position or at 0, 0.
        assertNull(places.thenAndNowSpot(account.id, 1))
        assertNull(places.thenAndNowSpot(account.id, 4))
        assertNull(places.thenAndNowSpot(account.id, 5))
    }

    @Test
    fun beforeTheServerAnsweredPlacesComeFromTheIndex() = runTest {
        val list = places.places(account.id).first()

        assertEquals(PlaceSource.INDEX, list.source)
        val byName = list.places.associateBy { it.name }
        assertEquals(setOf("Lisbon", "Porto"), byName.keys)
        // Count and the newest photo as the cover.
        assertEquals(2, byName.getValue("Lisbon").itemCount)
        assertEquals(2L, byName.getValue("Lisbon").cover)
        assertEquals("PT", byName.getValue("Lisbon").countryCode)
        assertEquals("e2", byName.getValue("Lisbon").coverEtag)
    }

    @Test
    fun theServersListIsShownAsItIsAndKeptOffline() = runTest {
        service.places =
            listOf(RemotePlace("Lisbon", 5, cover = 2, countryCode = null), RemotePlace("Sintra", 1, 99, null))

        places.refresh(account)

        val list = places.places(account.id).first()
        assertEquals(PlaceSource.SERVER, list.source)
        assertEquals(
            listOf(Place("Lisbon", 5, cover = 2, coverEtag = "e2"), Place("Sintra", 1, cover = 99)),
            list.places.sortedBy { it.name },
        )
        // Offline: the last list stays.
        service.failure = NetworkFailure.UNREACHABLE
        try {
            places.refresh(account)
            fail("refresh should fail offline")
        } catch (e: NetworkException) {
            assertEquals(NetworkFailure.UNREACHABLE, e.failure)
        }
        assertEquals(2, places.places(account.id).first().places.size)
        // A place the server no longer has goes.
        service.failure = null
        service.places = listOf(RemotePlace("Lisbon", 5, cover = 2, countryCode = null))
        places.refresh(account)
        assertEquals(listOf("Lisbon"), places.places(account.id).first().places.map { it.name })
    }

    @Test
    fun withoutPlacesOnTheServerNothingIsAskedAndTheIndexIsUsed() = runTest {
        serverFeatures.value = ServerFeatures("33.0.0", places = false)

        places.refresh(account)

        assertEquals(0, service.requests)
        assertEquals(PlaceSource.INDEX, places.places(account.id).first().source)
    }

    @Test
    fun theMapHasEveryLocatedPhotoAndAPlacesOrAreasGridItsOwn() = runTest {
        val points = places.mapPoints(account.id).first()

        // Not the photo without GPS, nor the one at 0, 0.
        assertEquals(listOf(1L, 2L, 3L), points.map { it.id }.sorted())
        assertEquals("e1", points.single { it.id == 1L }.etag)
        assertEquals(listOf(2L, 1L), library.placeTimeline(account.id, "Lisbon").first().map { it.fileId })
        val lisbon = MapArea(west = -9.2, south = 38.7, east = -9.1, north = 38.8)
        assertEquals(listOf(2L, 1L), library.areaTimeline(account.id, lisbon).first().map { it.fileId })
        // Within the time range only (end excluded).
        val early = lisbon.copy(from = 0, to = 300)
        assertEquals(listOf(1L), library.areaTimeline(account.id, early).first().map { it.fileId })
        // An area across the antimeridian finds nothing here; one around Portugal finds all three.
        assertTrue(library.areaTimeline(account.id, MapArea(170.0, -10.0, -170.0, 10.0)).first().isEmpty())
        val portugal = MapArea(west = -10.0, south = 36.0, east = -6.0, north = 42.0)
        assertEquals(3, library.areaTimeline(account.id, portugal).first().size)
    }

    /**
     * A country's photos (TG-3): the photo's own country, else its place's in the server's list (Porto, once the
     * server says Porto is in Portugal); a year's only.
     */
    @Test
    fun aCountrysPhotos() = runTest {
        val before = library.countryTimeline(account.id, MapSelection.OfCountry("PT")).first()
        assertEquals(listOf(2L), before.map { it.fileId })
        service.places = listOf(RemotePlace("Porto", 1, cover = 3, countryCode = "PT"))
        places.refresh(account)
        val all = library.countryTimeline(account.id, MapSelection.OfCountry("PT")).first().map { it.fileId }
        assertEquals(listOf(2L, 3L), all.sorted())
        val early = library.countryTimeline(account.id, MapSelection.OfCountry("PT", from = 0, to = 250)).first()
        assertEquals(listOf(3L), early.map { it.fileId })
        assertTrue(library.countryTimeline(account.id, MapSelection.OfCountry("ES")).first().isEmpty())
    }

    @Test
    fun placesAreFoundByNameInTheIndex() = runTest {
        val found = places.knownPlaces(account.id, "lis")

        assertEquals(listOf("Lisbon"), found.map { it.name })
        assertEquals(2, found.single().count)
        assertEquals("PT", found.single().countryCode)
        assertEquals(38.725, found.single().coordinate.latitude, 1e-9)
        assertTrue(places.knownPlaces(account.id, "x").isEmpty())
    }
}
