/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.places

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import com.nextcloud.photos.core.domain.places.GeoCoordinate
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** A place a name was found as: its name, the address or region below it, and its position. */
data class NamedPlace(val name: String, val detail: String?, val coordinate: GeoCoordinate)

/**
 * Places by name from the device's location service (SPEC §7.16 "Set location…", as iOS `LocationFixForm`'s MapKit
 * search): Android's `Geocoder`, Google's on most phones, none on some without Play Services ([available] false). Only
 * the typed text is sent, and only when the user searches.
 */
interface PlaceNameLookup {
    val available: Boolean

    /** At most [limit] places for [query]; throws [IOException] when the service cannot be asked. */
    suspend fun find(query: String, limit: Int): List<NamedPlace>
}

@Singleton
class PlatformPlaceNameLookup @Inject constructor(@ApplicationContext private val context: Context) : PlaceNameLookup {
    override val available: Boolean get() = Geocoder.isPresent()

    override suspend fun find(query: String, limit: Int): List<NamedPlace> {
        val geocoder = Geocoder(context, Locale.getDefault())
        val addresses = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { continuation ->
                geocoder.getFromLocationName(
                    query,
                    limit,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            continuation.resume(addresses.toList())
                        }

                        override fun onError(errorMessage: String?) {
                            continuation.resumeWith(Result.failure(IOException(errorMessage ?: "Geocoder failed")))
                        }
                    },
                )
            }
        } else {
            withContext(Dispatchers.IO) {
                try {
                    @Suppress("DEPRECATION") // the listener is API 33+
                    geocoder.getFromLocationName(query, limit).orEmpty()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IllegalArgumentException) {
                    throw IOException(e)
                }
            }
        }
        return addresses.filter { it.hasLatitude() && it.hasLongitude() }.map { it.toNamedPlace(query) }
    }
}

/** The address as a name and the rest below it ("Belém" · "Lisbon, Portugal"). */
internal fun Address.toNamedPlace(query: String): NamedPlace {
    val lines = (0..maxAddressLineIndex).mapNotNull { getAddressLine(it)?.takeIf(String::isNotBlank) }
    val name = featureName?.takeIf { it.isNotBlank() && it.any(Char::isLetter) }
        ?: locality ?: adminArea ?: countryName ?: lines.firstOrNull() ?: query
    val region = listOfNotNull(locality, adminArea, countryName).distinct().filter { it != name }
    val detail = lines.firstOrNull()?.takeIf { it != name } ?: region.joinToString(", ").takeIf(String::isNotEmpty)
    return NamedPlace(name, detail, GeoCoordinate(latitude, longitude))
}
