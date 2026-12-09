/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.cleanup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.cleanup.DuplicateSet
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.cleanup.Cleanup
import com.nextcloud.photos.core.domain.cleanup.Duplicates
import com.nextcloud.photos.feature.discover.folders.FolderImages
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Clean up (SPEC §7.15): the overview, duplicates and a section's grid. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class CleanUpScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val images = FolderImages { preview, modifier ->
        Box(modifier.background(COLORS[(preview.fileId % COLORS.size).toInt()]))
    }

    private val mib = 1024L * 1024
    private val sets = listOf(
        DuplicateSet(
            Duplicates.Group(
                "a",
                listOf(
                    item(1, "/InstantUpload/Camera/IMG_0001.jpg", 4 * mib),
                    item(2, "/Photos/2024/IMG_0001.jpg", 4 * mib),
                ),
            ),
            Duplicates.Keeper(1, Duplicates.KeepReason.OLDEST),
        ),
        DuplicateSet(
            Duplicates.Group(
                "b",
                listOf(
                    item(3, "/Photos/Holiday/beach.jpg", 3 * mib, favorite = true),
                    item(4, "/Backup/beach.jpg", 3 * mib),
                    item(5, "/Shared/beach.jpg", 3 * mib, permissions = "SRG", mountType = "shared"),
                ),
            ),
            Duplicates.Keeper(3, Duplicates.KeepReason.FAVORITE),
        ),
    )
    private val candidates = Cleanup.candidates(
        listOf(
            item(10, "/Photos/Screenshot_20240101.png", 2 * mib, mime = "image/png"),
            item(11, "/InstantUpload/Screenshots/IMG_1.jpg", mib),
            item(12, "/Photos/Screen Recording 2024.mov", 80 * mib, mime = "video/quicktime"),
            item(13, "/Photos/Wedding.mp4", 1400 * mib, mime = "video/mp4"),
            item(14, "/Photos/Drone.mp4", 620 * mib, mime = "video/mp4"),
            item(15, "/Photos/Concert.mov", 210 * mib, mime = "video/quicktime"),
        ),
    )
    private fun reviews(chosen: Map<String, Long> = emptyMap()) = sets.map {
        DuplicateReview(it, chosen[it.id] ?: it.suggested.fileId, userChose = it.id in chosen)
    }

    private val full = CleanUpUiState(duplicates = reviews(), candidates = candidates)

    private fun capture(darkTheme: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) { Surface { content() } }
        }
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun overview() = capture { CleanUpScreen(full, images, CleanUpActions(), onBack = {}) }

    @Test
    @Config(qualifiers = "+night")
    fun overviewDark() = capture(darkTheme = true) { CleanUpScreen(full, images, CleanUpActions(), onBack = {}) }

    @Test
    fun looking() = capture { CleanUpScreen(CleanUpUiState(), images, CleanUpActions(), onBack = {}) }

    @Test
    fun nothingToCleanUp() = capture {
        CleanUpScreen(CleanUpUiState(emptyList(), emptyList()), images, CleanUpActions(), onBack = {})
    }

    @Test
    fun duplicates() = capture {
        DuplicatesScreen(full.copy(duplicates = reviews(mapOf("b" to 4L))), images, CleanUpActions(), onBack = {})
    }

    @Test
    fun duplicatesConfirm() = capture {
        val confirm = CleanUpDelete(listOf(sets[0].group.items[1]), albums = listOf("Summer 2024", "Family"))
        DuplicatesScreen(full.copy(confirm = confirm), images, CleanUpActions(), onBack = {})
    }

    @Test
    fun largeVideosSelected() = capture {
        val state = full.copy(selection = setOf(13L, 15L))
        CandidatesScreen(CleanUpSection.LARGE_VIDEOS, state, images, CleanUpActions(), onBack = {})
    }

    @Test
    @Config(qualifiers = "+night")
    fun screenshotsDark() = capture(darkTheme = true) {
        CandidatesScreen(CleanUpSection.SCREENSHOTS, full, images, CleanUpActions(), onBack = {})
    }

    @Test
    fun noScreenshots() = capture {
        val empty = CleanUpUiState(emptyList(), emptyList())
        CandidatesScreen(CleanUpSection.SCREENSHOTS, empty, images, CleanUpActions(), onBack = {})
    }

    private companion object {
        val COLORS = listOf(Color(0xFF7FA6C9), Color(0xFFC9A27F), Color(0xFF8FBF8F), Color(0xFFB59BD1))
    }
}
