/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import com.nextcloud.photos.core.model.MapArea

/** What a marker or the map opens (MP-1): a photo of a single-photo marker, or the photos of an area. */
class MapActions(val onOpenPhoto: (fileId: Long, area: MapArea) -> Unit, val onOpenArea: (MapArea) -> Unit)
