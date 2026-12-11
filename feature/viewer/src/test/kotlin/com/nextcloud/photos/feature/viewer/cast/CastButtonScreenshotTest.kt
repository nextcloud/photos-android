/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.cast

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.cast.CastDevice
import com.nextcloud.photos.core.data.cast.CastState
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Cast button (SPEC §7.2) in each state, on the viewer's dark top bar, and the device picker. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class CastButtonScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val devices = listOf(
        CastDevice("1", "Living room TV", "Chromecast with Google TV"),
        CastDevice("2", "Kitchen display", null),
    )

    @Test
    fun buttonStates() {
        val states = listOf(
            CastState.Unsupported,
            CastState.NoDevices,
            CastState.Available(devices),
            CastState.Connecting("Living room TV"),
            CastState.Connected("Living room TV", "s"),
        )
        compose.setContent {
            PhotosTheme(darkTheme = true) {
                Row(
                    Modifier.background(Color.Black).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White)
                    states.forEach { CastButton(it, onClick = {}, colors = colors) }
                }
            }
        }
        // Hidden without Cast and while no device is found.
        compose.onAllNodesWithContentDescription("Cast to TV").assertCountEquals(1)
        compose.onNodeWithContentDescription("Connecting to Living room TV").assertExists()
        compose.onNodeWithContentDescription("Casting to Living room TV").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun clickOpensThePicker() {
        var clicks = 0
        compose.setContent { PhotosTheme { CastButton(CastState.Available(devices), onClick = { clicks++ }) } }

        compose.onNodeWithContentDescription("Cast to TV").performClick()

        assertEquals(1, clicks)
    }

    private fun picker(state: CastState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Box(Modifier.fillMaxSize()) {
                    CastDevicePicker(state, onConnect = {}, onDisconnect = {}, onDismiss = {})
                }
            }
        }
    }

    @Test
    fun pickerWithDevices() {
        picker(CastState.Available(devices))
        compose.onNodeWithText("Kitchen display").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    @Config(qualifiers = "+night")
    fun pickerSearchingDark() {
        picker(CastState.NoDevices, darkTheme = true)
        compose.onNodeWithText("Looking for devices on your network…").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun pickerWhileCasting() {
        picker(CastState.Connected("Living room TV", "s"))
        compose.onNodeWithText("Stop casting").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }
}
