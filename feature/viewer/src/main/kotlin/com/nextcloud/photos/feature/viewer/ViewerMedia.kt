/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import com.nextcloud.photos.core.data.exif.ExifRepository
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.ArchiveRepository
import com.nextcloud.photos.core.data.media.MediaProbes
import com.nextcloud.photos.core.data.media.Originals
import com.nextcloud.photos.core.data.offline.OfflineStore
import com.nextcloud.photos.core.data.people.PeopleRepository
import com.nextcloud.photos.core.data.places.PlaceRepository
import com.nextcloud.photos.core.data.tags.TagRepository
import javax.inject.Inject

/**
 * What the viewer reads beyond the index: camera details, motion parts, originals and the copies kept offline
 * (SPEC §5.4, §7.4, §7.19).
 */
class ViewerMedia @Inject constructor(
    val exif: ExifRepository,
    val probes: MediaProbes,
    val originals: Originals,
    val offline: OfflineStore,
    /** Archive and unarchive (SPEC §7.13). */
    val archives: ArchiveRepository,
    /** The photo's tags in the info pane (SPEC §7.10). */
    val tags: TagRepository,
    /** "Then and now" of the photo shown (iOS §15.6). */
    val places: PlaceRepository,
    /** The faces in the photo for the info pane (as iOS), where the server has Recognize. */
    val people: PeopleRepository,
    val features: ServerFeaturesRepository,
)
