/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.places

import com.nextcloud.android.lib.resources.photos.places.GetPhotoPlacesRemoteOperation
import com.nextcloud.photos.core.network.CertificateTrust
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NextcloudClientFactory
import com.nextcloud.photos.core.network.dataOrThrow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A place as the server lists it (photos-apple photos-server-api.md §9): a city name with the count and a cover of the
 * user's own images there; [countryCode] only from Photos with the extended API (null otherwise, empty if unknown).
 */
data class RemotePlace(val name: String, val itemCount: Int, val cover: Long?, val countryCode: String?)

/**
 * The places of the Photos DAV tree (SPEC §7.8), through android-library's places operation (android-library#2239), so
 * it also works for SSO accounts. Failures are [com.nextcloud.photos.core.network.NetworkException]s.
 */
interface PlaceService {
    suspend fun places(credentials: ClientCredentials): List<RemotePlace>
}

@Singleton
class LibraryPlaceService @Inject constructor(
    private val clients: NextcloudClientFactory,
    private val certificates: CertificateTrust,
) : PlaceService {
    override suspend fun places(credentials: ClientCredentials): List<RemotePlace> = certificates.retrying {
        withContext(Dispatchers.IO) {
            GetPhotoPlacesRemoteOperation().execute(clients.nextcloudClient(credentials)).dataOrThrow()
        }
    }.map { RemotePlace(it.name, it.itemCount ?: 0, it.lastPhotoFileId, it.countryCode) }
}
