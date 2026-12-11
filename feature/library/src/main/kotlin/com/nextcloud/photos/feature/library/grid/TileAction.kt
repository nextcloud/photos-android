/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.view.View
import androidx.core.view.ViewCompat
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.feature.library.R

/** A custom accessibility action on a photo tile (SPEC §6.5): TalkBack's actions menu, Switch Access. */
data class TileAction(val label: String, val run: () -> Unit)

/** Replaces the tile's custom accessibility actions with those of [photo]. */
internal fun View.bindTileActions(photo: GridItem.Photo, actions: (GridItem.Photo) -> List<TileAction>) {
    @Suppress("UNCHECKED_CAST")
    (getTag(R.id.tile_accessibility_actions) as? List<Int>)?.forEach { ViewCompat.removeAccessibilityAction(this, it) }
    val ids = actions(photo).map { action ->
        ViewCompat.addAccessibilityAction(this, action.label) { _, _ ->
            action.run()
            true
        }
    }
    setTag(R.id.tile_accessibility_actions, ids)
}
