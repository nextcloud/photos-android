/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.model.MediaKind

/**
 * Copy Edits on one edited photo and Paste Edits on a selection with photos (SPEC §7.16, as iOS
 * `MediaGridScreen.editLookActions`); videos are not edited.
 */
internal fun editLookEntries(state: LibraryUiState, actions: SelectionActions, selectedPhotos: List<GridItem.Photo>) =
    buildList<Pair<Int, () -> Unit>> {
        val images = selectedPhotos.filter { it.entry.kind == MediaKind.IMAGE }
        if (images.isEmpty()) return@buildList
        val copy = actions.onCopyEdits
        val single = images.singleOrNull()?.takeIf { selectedPhotos.size == 1 }?.entry?.fileId
        if (copy != null && single != null && actions.canCopyEdits(single)) {
            add(R.string.library_copy_edits to { copy(single) })
        }
        val paste = actions.onPasteEdits
        if (paste != null && state.canPasteEdits) add(R.string.library_paste_edits to paste)
    }
