/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.places

import android.content.Context
import android.location.Geocoder
import android.os.Build
import androidx.core.content.edit
import com.nextcloud.photos.core.domain.places.GeoCoordinate
import com.nextcloud.photos.core.logging.PhotosLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** The country of a position from the device's location service; [available] false where it has none. */
interface ReverseGeocoder {
    val available: Boolean

    /** The ISO 3166 code at [coordinate], null for none (the sea); throws [IOException] when it cannot be asked. */
    suspend fun countryCode(coordinate: GeoCoordinate): String?
}

/**
 * Countries of places the server knows none for (TG-3, as iOS `CountryLookup`): only after the user asked in Countries
 * (their positions go to the device's location service — Google's on most phones; none on phones without one), at
 * most [MAXIMUM_PER_RUN] places a run, one every [INTERVAL_MS]. Answers are kept on this device by position rounded to
 * 0.1° ("none" too); failures are asked again next time.
 */
@Singleton
class CountryLookup(
    context: Context,
    private val geocoder: ReverseGeocoder,
    private val interval: Long = INTERVAL_MS,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context, PlatformGeocoder(context))

    private val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val json = Json
    private val mutableAllowed = MutableStateFlow(preferences.getBoolean(ALLOWED, false))
    private val mutableCodes = MutableStateFlow(readCodes())
    private val mutableRunning = MutableStateFlow(false)
    private val lock = Mutex()

    /** The device has a location service to ask. */
    val available: Boolean get() = geocoder.available

    /** The user allowed looking countries up (Countries' button); then it runs whenever Countries opens. */
    val allowed: StateFlow<Boolean> = mutableAllowed.asStateFlow()

    /** The answers by [key]: a country code, or "" for none. */
    val codes: StateFlow<Map<String, String>> = mutableCodes.asStateFlow()

    /** A lookup is running. */
    val running: StateFlow<Boolean> = mutableRunning.asStateFlow()

    fun allow() {
        preferences.edit { putBoolean(ALLOWED, true) }
        mutableAllowed.value = true
    }

    /** The country found for [coordinate], null when none was found or it was not asked yet. */
    fun code(coordinate: GeoCoordinate): String? = codes.value[key(coordinate)]?.takeIf(String::isNotEmpty)

    /**
     * Asks for the countries of [places] not asked before, the first [MAXIMUM_PER_RUN] of them (as iOS); nothing
     * unless [allowed] and [available]. Returns how many were asked.
     */
    suspend fun lookUp(places: List<GeoCoordinate>): Int {
        if (!allowed.value || !available) return 0
        return lock.withLock {
            val wanted = places.map(::key).distinct().filter { it !in codes.value }.take(MAXIMUM_PER_RUN)
            if (wanted.isEmpty()) return@withLock 0
            mutableRunning.value = true
            try {
                var asked = 0
                for ((index, pair) in wanted.mapNotNull { key -> parse(key)?.let { key to it } }.withIndex()) {
                    val (key, coordinate) = pair
                    if (index > 0) delay(interval)
                    val code = try {
                        geocoder.countryCode(coordinate)
                    } catch (e: IOException) {
                        // Offline, or the service failed: asked again next time.
                        PhotosLog.d(TAG, "Country not looked up", e)
                        continue
                    }
                    asked++
                    mutableCodes.value = mutableCodes.value + (key to code?.uppercase(Locale.ROOT).orEmpty())
                    preferences.edit { putString(CODES, json.encodeToString(mutableCodes.value)) }
                }
                asked
            } finally {
                mutableRunning.value = false
            }
        }
    }

    private fun readCodes(): Map<String, String> = preferences.getString(CODES, null)?.let { text ->
        runCatching { json.decodeFromString<Map<String, String>>(text) }.getOrNull()
    }.orEmpty()

    companion object {
        const val MAXIMUM_PER_RUN = 40
        const val INTERVAL_MS = 1_500L
        private const val FILE = "travel"
        private const val ALLOWED = "travelLookUpCountries"
        private const val CODES = "travelCountryCodes"
        private const val TAG = "CountryLookup"

        /** Where an answer is kept: the position rounded to 0.1° (as iOS, "%.1f,%.1f"). */
        fun key(coordinate: GeoCoordinate): String =
            String.format(Locale.ROOT, "%.1f,%.1f", coordinate.latitude, coordinate.longitude)

        private fun parse(key: String): GeoCoordinate? {
            val (latitude, longitude) = key.split(',').mapNotNull(String::toDoubleOrNull).takeIf { it.size == 2 }
                ?: return null
            return GeoCoordinate(latitude, longitude)
        }
    }
}

/**
 * Android's `Geocoder`: the device's location service (Google's on most phones, none on some without Play Services).
 */
private class PlatformGeocoder(private val context: Context) : ReverseGeocoder {
    override val available: Boolean get() = Geocoder.isPresent()

    override suspend fun countryCode(coordinate: GeoCoordinate): String? {
        val geocoder = Geocoder(context, Locale.ROOT)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { continuation ->
                geocoder.getFromLocation(
                    coordinate.latitude,
                    coordinate.longitude,
                    1,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<android.location.Address>) {
                            continuation.resume(addresses.firstOrNull()?.countryCode)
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
                    geocoder.getFromLocation(coordinate.latitude, coordinate.longitude, 1)?.firstOrNull()?.countryCode
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IllegalArgumentException) {
                    throw IOException(e)
                }
            }
        }
    }
}
