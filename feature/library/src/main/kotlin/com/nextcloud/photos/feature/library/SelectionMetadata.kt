/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.model.MetadataEditMode

/** Dates and places of the user's own files (SPEC §7.16); stacks change with all their copies (TL-6). */
internal fun metadataEntries(actions: SelectionActions, selectedPhotos: List<GridItem.Photo>) = buildList {
    val edit = actions.onEditMetadata?.takeIf { selectedPhotos.any { it.entry.isInOwnFiles } } ?: return@buildList
    add(R.string.library_adjust_date to { edit(MetadataEditMode.DATE) })
    add(R.string.library_set_location to { edit(MetadataEditMode.PLACE) })
    add(R.string.library_rename to { edit(MetadataEditMode.RENAME) })
}
