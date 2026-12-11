/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.family

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.FamilyLibrarySettings
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.model.SharedFolder
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.feature.discover.people.PersonCovers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings › Family library (SPEC §8, as iOS §16.7.2). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class FamilySetupScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val family = SharedFolder("/Family", SharedFolder.Kind.OWN, sharedWith = listOf("Ben", "Family"))
    private val folders = listOf(
        family,
        SharedFolder("/Grandpa's scans", SharedFolder.Kind.RECEIVED, "Grandpa"),
        SharedFolder("/Team Smith", SharedFolder.Kind.GROUP_FOLDER),
    )
    private val people = listOf(Person(1, "Anna", 120), Person(2, "Ben", 80))

    private fun show(
        state: FamilySetupUiState,
        darkTheme: Boolean = false,
        actions: FamilySetupActions = FamilySetupActions(),
    ) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                FamilySetupScreen(state, PersonCovers.None, onBack = {}, actions = actions)
            }
        }
    }

    /** Set up: the chosen folder, one member, and a folder outside the timeline folders. */
    @Test
    fun setUp() {
        var chosen: SharedFolder? = null
        show(
            FamilySetupUiState(
                settings = FamilyLibrarySettings(family, listOf("Anna")),
                folders = FamilyFolders(folders),
                people = people,
                dismissed = 3,
                inLibrary = false,
            ),
            actions = FamilySetupActions(onChoose = { chosen = it }),
        )
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Team Smith").performClick()
        assertEquals("/Team Smith", chosen?.path)
    }

    @Test
    @Config(qualifiers = "+night")
    fun setUpDark() {
        show(
            FamilySetupUiState(FamilyLibrarySettings(family), FamilyFolders(folders), people),
            darkTheme = true,
        )
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** Not set up yet, while the folders are looked for and without named people. */
    @Test
    fun lookingForFolders() {
        show(FamilySetupUiState())
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun noFoldersOrOffline() {
        show(FamilySetupUiState(folders = FamilyFolders(emptyList(), NetworkFailure.UNREACHABLE)))
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** Font scale 200 % (SPEC §6.5). */
    @Test
    @Config(fontScale = 2.0f)
    fun setUpLargeFont() {
        show(FamilySetupUiState(FamilyLibrarySettings(family), FamilyFolders(folders), people))
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }
}
