/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.library

import com.nextcloud.photos.core.network.index.RemotePhoto

internal fun RemotePhoto.toEntityForTest() = toEntity("/Photos", generation = 0)
