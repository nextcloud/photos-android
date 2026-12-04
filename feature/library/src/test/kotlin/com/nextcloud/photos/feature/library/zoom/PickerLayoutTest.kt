/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.zoom

import org.junit.Assert.assertEquals
import org.junit.Test

/** How the zoom picker fits its words into the width (natural, shared and wrapped, or scrolling). */
class PickerLayoutTest {
    private val french = listOf(SegmentWidth(80, 80), SegmentWidth(60, 60), SegmentWidth(64, 64), SegmentWidth(160, 80))

    @Test
    fun naturalWhenTheWordsFit() =
        assertEquals(PickerFit(PickerLayout.NATURAL, listOf(80, 60, 64, 160)), PickerFit.of(french, 364))

    /** Single words keep their width; "Toutes les photos" wraps into what is left. */
    @Test
    fun sharedWhenTheLongestWordsStillFit() =
        assertEquals(PickerFit(PickerLayout.SHARED, listOf(80, 60, 64, 116)), PickerFit.of(french, 320))

    @Test
    fun scrollingWhenAWordCannotFit() =
        assertEquals(PickerFit(PickerLayout.SCROLLING, listOf(80, 60, 64, 160)), PickerFit.of(french, 200))
}
