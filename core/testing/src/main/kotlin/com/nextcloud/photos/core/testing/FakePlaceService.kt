/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.network.places.PlaceService
import com.nextcloud.photos.core.network.places.RemotePlace

/** The server's places in memory (SPEC §7.8), or [failure] for every request. */
class FakePlaceService(var places: List<RemotePlace> = emptyList()) : PlaceService {
    var failure: NetworkFailure? = null
    var requests = 0

    override suspend fun places(credentials: ClientCredentials): List<RemotePlace> {
        requests++
        failure?.let { throw NetworkException(it) }
        return places
    }
}
