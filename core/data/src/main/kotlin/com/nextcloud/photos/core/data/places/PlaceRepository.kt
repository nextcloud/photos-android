/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.places

import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.database.library.LocatedRow
import com.nextcloud.photos.core.database.library.PlaceEntity
import com.nextcloud.photos.core.database.library.PlaceRow
import com.nextcloud.photos.core.domain.map.MapPoint
import com.nextcloud.photos.core.domain.places.GeoCoordinate
import com.nextcloud.photos.core.domain.places.KnownPlace
import com.nextcloud.photos.core.domain.places.KnownPlaces
import com.nextcloud.photos.core.domain.places.LocatedItem
import com.nextcloud.photos.core.domain.places.ThenAndNow
import com.nextcloud.photos.core.domain.places.ThenAndNowSpot
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.Place
import com.nextcloud.photos.core.network.places.PlaceService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Where the places of the list come from (SPEC §7.8). */
enum class PlaceSource {
    /** The server's places list (`/remote.php/dav/photos/<user>/places/`), as read last. */
    SERVER,

    /** The library index's place names: the server has no places list, or it was not read yet. */
    INDEX,
}

data class PlaceList(val places: List<Place>, val source: PlaceSource)

/** Geotagged photos of the index and the ETags of their previews. */
data class LocatedPhotos(val items: List<LocatedItem>, val etags: Map<Long, String>)

/**
 * The places and the map's photos (SPEC §7.8 MP-1, MP-2). The list is the server's places list where the server has
 * one (iOS PL-2: as the server shows it), kept in the library database so that it shows offline; until it was read
 * once, and on servers without places, it is made from the place names of the library index. The map always uses the
 * index's GPS (the whole library, iOS MP-1).
 */
@Singleton
class PlaceRepository @Inject constructor(
    private val databases: LibraryDatabases,
    private val credentials: AccountCredentialsProvider,
    private val service: PlaceService,
    private val features: ServerFeaturesRepository,
) {
    fun places(account: AccountId): Flow<PlaceList> {
        val dao = databases.get(account).placeDao()
        return combine(dao.observeAll(), dao.observeIndexPlaces(), features.observe(account)) { server, index, f ->
            if (f?.places == true && server.isNotEmpty()) {
                PlaceList(server.map { it.toPlace() }, PlaceSource.SERVER)
            } else {
                PlaceList(index.map { it.toPlace() }, PlaceSource.INDEX)
            }
        }.distinctUntilChanged()
    }

    /**
     * The places of the library index only: places of photos that are in the library and not archived (system search,
     * SPEC §7.23, as iOS: the server's list also counts archived photos).
     */
    fun indexPlaces(account: AccountId): Flow<List<Place>> = databases.get(account).placeDao().observeIndexPlaces()
        .map { rows -> rows.map { it.toPlace() } }
        .distinctUntilChanged()

    /** Reads the server's places list; nothing on servers without places. Failures are network exceptions. */
    suspend fun refresh(account: Account) {
        if (features.observeCurrent(account)?.places != true) return
        val places = service.places(credentials.credentials(account))
        databases.get(account.id).placeDao().replace(
            places.map { PlaceEntity(it.name, it.itemCount, it.cover, it.countryCode) },
        )
    }

    /** Every geotagged photo of the library for the map (MP-1). */
    fun mapPoints(account: AccountId): Flow<List<MapPoint>> = databases.get(account).placeDao().observeMapPoints()
        .distinctUntilChanged()
        .map { rows -> rows.map { MapPoint(it.fileId, it.latitude, it.longitude, it.captureTime, it.etag) } }
        .flowOn(Dispatchers.Default)

    /**
     * Every geotagged photo with its place, country and favourite ("Then and now" and travel, iOS §15.6), and the
     * ETags of their previews.
     */
    fun located(account: AccountId): Flow<LocatedPhotos> = databases.get(account).placeDao().observeLocated()
        .distinctUntilChanged()
        .map { rows ->
            LocatedPhotos(
                items = rows.map { it.toLocated() },
                etags = rows.associate { it.fileId to it.etag },
            )
        }
        .flowOn(Dispatchers.Default)

    /**
     * The "Then and now" spot around one photo (the viewer's menu item, as iOS `thenAndNowSpot(around:)`): the photos
     * within 100 m of it, when they span two years or more; null otherwise or when it has no position.
     */
    suspend fun thenAndNowSpot(account: AccountId, fileId: Long): ThenAndNowSpot? = withContext(Dispatchers.IO) {
        val dao = databases.get(account).placeDao()
        val item = dao.located(fileId)?.toLocated() ?: return@withContext null
        val box = ThenAndNow.searchBox(item.coordinate)
        val nearby = dao.locatedIn(box.west, box.south, box.east, box.north).map { it.toLocated() }
        withContext(Dispatchers.Default) { ThenAndNow.spotAround(item, nearby) }
    }

    private fun LocatedRow.toLocated() =
        LocatedItem(fileId, captureTime, GeoCoordinate(latitude, longitude), place, placeCountry, favorite)

    /**
     * The library's places whose name matches [query] (SPEC §7.16 "Set location…": found by name without asking
     * anyone), at most [KnownPlaces.LIMIT].
     */
    suspend fun knownPlaces(account: AccountId, query: String): List<KnownPlace> = withContext(Dispatchers.Default) {
        KnownPlaces.search(query, KnownPlaces.from(located(account).first().items))
    }

    private fun PlaceRow.toPlace() = Place(
        name = name,
        itemCount = itemCount,
        cover = cover,
        countryCode = countryCode?.takeIf(String::isNotBlank),
        coverEtag = coverEtag.orEmpty(),
        coverBlurHash = coverBlurHash,
    )
}
