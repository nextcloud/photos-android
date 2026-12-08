/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.places

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.designsystem.PhotosTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A map style that fails to load (MP-1: no connection, tile server down) shows a message with a retry. */
@RunWith(AndroidJUnit4::class)
class MapOrFailureTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aFailedStyleShowsTheMessageAndRetries() {
        var failed by mutableStateOf(false)
        var retries by mutableIntStateOf(0)
        compose.setContent {
            PhotosTheme {
                MapOrFailure(failed = failed, onRetry = { retries++ }, modifier = Modifier) { Text("the map") }
            }
        }
        compose.onNodeWithText("the map").assertIsDisplayed()

        // MapLibre reports the failed style load.
        failed = true

        compose.onNodeWithText("Map not available").assertIsDisplayed()
        compose.onNodeWithText("the map").assertDoesNotExist()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, retries)

        // The retry's new map loads.
        failed = false
        compose.onNodeWithText("the map").assertIsDisplayed()
    }
}
