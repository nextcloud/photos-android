/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.organize

import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.MetadataEdit
import com.nextcloud.photos.core.model.MetadataEditMode
import com.nextcloud.photos.core.model.MetadataEditResult
import com.nextcloud.photos.core.model.MetadataProblem
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.feature.organize.MetadataEditFixtures.state
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import java.util.TimeZone

/** The metadata sheet (SPEC §7.16): both tabs, the notes, the result. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class MetadataEditScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val map = FixedLocationPicker(LatLng(48.8566, 2.3522))

    private fun show(
        state: MetadataEditUiState,
        actions: MetadataEditActions = MetadataEditActions(),
        dark: Boolean = false,
    ) {
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        compose.setContent {
            PhotosTheme(darkTheme = dark) {
                Surface { MetadataEditContent(state, actions, map = map, trackMap = PlainTrackMap) }
            }
        }
    }

    @Test
    fun dateShift() {
        show(state.copy(date = DateForm(hours = 2, minutes = -15)))
        compose.onNodeWithText("Apply").assertIsEnabled()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun dateUnchanged() {
        show(state)
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    @Config(qualifiers = "+night")
    fun dateZoneDark() {
        show(state.copy(date = DateForm(zone = "Asia/Tokyo"), writesIntoFiles = true), dark = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun place() {
        var chosen: PlaceForm? = null
        show(state.copy(mode = MetadataEditMode.PLACE), MetadataEditActions(onPlace = { chosen = it }))
        compose.onNodeWithText("Use this place").performClick()
        assertEquals(48.8566, chosen!!.latitude!!, 0.0)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun placeChosen() {
        show(state.copy(mode = MetadataEditMode.PLACE, place = PlaceForm(latitude = 48.8566, longitude = 2.3522)))
        compose.onNodeWithText("Sets the place of 3 items. 1 of them had another one.").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun placeSearch() {
        var chosen: PlaceResult? = null
        val search = PlaceSearch(
            query = "lis",
            online = true,
            known = listOf(PlaceResult("Lisbon", 38.72, -9.13, countryCode = "PT", photos = 42)),
            found = listOf(
                PlaceResult("Lisboa", 38.7223, -9.1393, detail = "Lisbon, Portugal"),
                PlaceResult("Lisbon", 44.0, -70.1, detail = "Maine, United States"),
            ),
        )
        show(
            state.copy(mode = MetadataEditMode.PLACE, placeSearch = search),
            MetadataEditActions(onPlaceChosen = { chosen = it }),
        )
        compose.onNodeWithText("Lisbon, Portugal").performClick()
        assertEquals("Lisboa", chosen?.name)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    @Config(qualifiers = "+night")
    fun placeSearchFailedDark() {
        val search = PlaceSearch(query = "Lisbon", online = true, failed = true)
        show(state.copy(mode = MetadataEditMode.PLACE, placeSearch = search), dark = true)
        compose.onNodeWithText("Places could not be searched. Check the connection and try again.").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun rename() {
        var form: RenameForm? = null
        val bobs = state.photos.last().let { it.copy(item = it.item.copy(permissions = "RGD")) }
        show(
            state.copy(
                mode = MetadataEditMode.RENAME,
                photos = state.photos.dropLast(1) + bobs,
                rename = RenameForm("Lisbon {counter}"),
            ),
            MetadataEditActions(onRename = { form = it }),
        )
        compose.onNodeWithText("Lisbon 001.jpg").assertExists()
        compose.onNodeWithText("Can't be renamed").assertExists()
        compose.onNodeWithText("Apply").assertIsEnabled()
        compose.onAllNodesWithText("Date").onLast().performClick()
        assertEquals("Lisbon {counter} {date}", form?.pattern)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun track() {
        var form: TrackForm? = null
        show(
            state.copy(
                mode = MetadataEditMode.TRACK,
                track = TrackForm(MetadataEditFixtures.track, listOf("Walk.gpx")),
            ),
            MetadataEditActions(onTrack = { form = it }),
        )
        compose.onNodeWithText("Choose another file…").assertExists()
        compose.onNodeWithText("Use the suggested correction (+1 h)").assertDoesNotExist()
        compose.onNodeWithText("15 min").performClick()
        assertEquals(15, form?.toleranceMinutes)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    @Config(qualifiers = "+night")
    fun trackChooseDark() {
        show(
            state.copy(mode = MetadataEditMode.TRACK, track = TrackForm(unreadable = listOf("notes.txt"))),
            dark = true,
        )
        compose.onNodeWithText("Choose GPX or KML file…").assertExists()
        compose.onNodeWithText("No track with times in notes.txt.").assertExists()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun result() {
        show(
            state.copy(
                result = MetadataEditResult(
                    changed = 2,
                    problems = listOf(
                        "From Bob.jpg" to MetadataProblem.READ_ONLY,
                        "IMG_0003.heic" to MetadataProblem.UNSUPPORTED_FORMAT,
                    ),
                    undo = listOf(MetadataEdit(1, serverTime = 1)),
                    rewroteFiles = true,
                ),
            ),
        )
        compose.onNodeWithText("Undo").assertIsEnabled()
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun progress() {
        show(state.copy(progress = EditProgress(2, 3)))
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }
}
