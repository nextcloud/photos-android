/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Pinching a photo smaller than the screen closes the viewer; a small pinch in springs back (SPEC §7.2). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PinchToCloseTest {
    @get:Rule
    val compose = createComposeRule()

    private val zoom = ZoomState()
    private var closed = 0

    private fun show() {
        compose.setContent {
            Box(Modifier.fillMaxSize().testTag(PHOTO).zoomable(zoom, onTap = {}, onPinchClose = { closed++ }))
        }
        compose.waitForIdle()
    }

    /** Fingers from [from] px apart to [to] px apart, around the centre. */
    private fun pinch(from: Float, to: Float) {
        compose.onNodeWithTag(PHOTO).performTouchInput {
            pinch(
                start0 = center - Offset(from / 2, 0f),
                end0 = center - Offset(to / 2, 0f),
                start1 = center + Offset(from / 2, 0f),
                end1 = center + Offset(to / 2, 0f),
            )
        }
        compose.waitForIdle()
    }

    @Test
    fun pinchingInFarClosesTheViewer() {
        show()
        pinch(from = 800f, to = 300f)
        assertEquals(1, closed)
    }

    @Test
    fun pinchingInALittleSpringsBack() {
        show()
        pinch(from = 800f, to = 760f)
        assertEquals(0, closed)
        assertEquals(1f, zoom.scale)
    }

    @Test
    fun pinchingOutOfAZoomedPhotoStopsAtTheScreensSize() {
        show()
        pinch(from = 300f, to = 900f)
        assertEquals(true, zoom.isZoomed)
        pinch(from = 900f, to = 100f)
        assertEquals(0, closed)
        assertEquals(1f, zoom.scale)
    }

    private companion object {
        const val PHOTO = "photo"
    }
}
