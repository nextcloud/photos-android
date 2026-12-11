/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.people

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.FaceBox
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.model.PersonCover
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The People view (PE-1, PE-2, "Unassigned faces" of PE-4), renaming and the person picker (PE-3). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PeopleScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    /**
     * A stand-in photo: a coloured background with a pale disc where the face is, so the screenshots show that the
     * cover is cropped to the face.
     */
    private val covers = PersonCovers { cover, whole, modifier ->
        Canvas(modifier) {
            drawRect(COLORS[(cover.fileId % COLORS.size).toInt()])
            val box = cover.box
            if (whole && box != null) {
                val center = Offset(
                    ((box.x + box.width / 2) * size.width).toFloat(),
                    ((box.y + box.height / 2) * size.height).toFloat(),
                )
                drawCircle(FACE, radius = (box.width * size.width / 2).toFloat(), center = center)
            }
        }
    }

    private val people = listOf(
        Person(1, "Anna", 128, PersonCover(1, "e1", FaceBox(0.1, 0.2, 0.15, 0.2), 3000, 2000)),
        Person(2, "Bob Example", 42, PersonCover(2, "e2", FaceBox(0.6, 0.1, 0.2, 0.3), 1600, 1066)),
        Person(7, "7", 17, PersonCover(3, "e3", FaceBox(0.4, 0.4, 0.2, 0.2), 1000, 1000)),
        Person(4, "Carla with a rather long name", 3, PersonCover(4, "", FaceBox(0.3, 0.3, 0.3, 0.3))),
        Person(5, "Dana", 2),
        Person(6, "Erik", 1, hidden = true, cover = PersonCover(5, "e5", FaceBox(0.5, 0.5, 0.2, 0.2), 800, 600)),
    )

    private fun list(state: PeopleUiState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                // As in the app: with "Unassigned faces" in the top bar (PE-4).
                Surface {
                    PeopleScreen(state, covers, onOpen = {
                    }, onBack = {}, actions = PeopleActions(onOpenUnassigned = {}))
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun people() = list(PeopleUiState(people = people, loaded = true))

    @Test
    @Config(qualifiers = "+night")
    fun peopleDark() = list(PeopleUiState(people = people, loaded = true), darkTheme = true)

    @Test
    fun hiddenPeopleShown() = list(PeopleUiState(people = people, loaded = true, showHidden = true))

    @Test
    fun noPeopleYet() = list(PeopleUiState(loaded = true))

    @Test
    fun firstLoad() = list(PeopleUiState(loaded = true, refreshing = true))

    @Test
    fun noAccess() = list(PeopleUiState(loaded = true, noAccess = true))

    @Test
    @Config(qualifiers = "+night")
    fun noAccessDark() = list(PeopleUiState(loaded = true, noAccess = true), darkTheme = true)

    @Test
    fun peopleOffline() = list(PeopleUiState(people = people.take(3), loaded = true, online = false))

    @Test
    fun peopleFailed() =
        list(PeopleUiState(people = people.take(3), loaded = true, failure = NetworkFailure.UNREACHABLE))

    private fun nameCard(person: Person, error: PersonActionError? = null, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface { Column { PersonNameCard(person, error, onSave = {}, onDismiss = {}) } }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun rename() = nameCard(people[0])

    @Test
    @Config(qualifiers = "+night")
    fun renameDark() = nameCard(people[0], darkTheme = true)

    @Test
    fun addNameTaken() = nameCard(people[2], PersonActionError.NAME_TAKEN)

    private fun picker(allowNew: Boolean, error: PersonActionError? = null, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface {
                    Column {
                        PersonPicker(
                            title = if (allowNew) "Move 3 photos to…" else "Merge Anna with…",
                            people = people.drop(1),
                            covers = covers,
                            onPick = {},
                            allowNew = allowNew,
                            error = error,
                        )
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun mergeWith() = picker(allowNew = false)

    @Test
    @Config(qualifiers = "+night")
    fun moveToAnotherPersonDark() = picker(allowNew = true, error = PersonActionError.NAME_DIGITS, darkTheme = true)

    private companion object {
        val COLORS = listOf(Color(0xFF4E7A9B), Color(0xFFB5835A), Color(0xFF6B8E5A), Color(0xFF8C6BA8))
        val FACE = Color(0xFFF2D7C0)
    }
}
