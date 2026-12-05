/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.zoom

import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.feature.library.LibraryUiState
import org.junit.Assert.assertEquals
import org.junit.Test

/** A tap on a photo of the Days level opens the viewer; the level stays (SPEC §6.4). */
class DayPhotoTapTest {
    @Test
    fun aDayPhotoOpensTheViewerAndKeepsTheDays() {
        val opened = mutableListOf<Long>()
        val zooms = mutableListOf<LibraryZoomLevel>()
        val navigator = ZoomNavigator().apply {
            state = LibraryUiState(zoom = LibraryZoomLevel.DAYS)
            onOpenPhoto = { opened += it }
            onZoom = { zooms += it }
        }

        navigator.openPhoto(TimelineEntry(42, 0, MediaKind.IMAGE, "image/jpeg", "e", 1, 1, false, false, null))

        assertEquals(listOf(42L), opened)
        assertEquals(emptyList<LibraryZoomLevel>(), zooms)
    }
}
