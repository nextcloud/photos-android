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
import com.nextcloud.photos.core.backup.DeviceSpace
import com.nextcloud.photos.core.data.cleanup.DuplicateSet
import com.nextcloud.photos.core.data.cleanup.SimilarCounts
import com.nextcloud.photos.core.data.cleanup.SimilarProgress
import com.nextcloud.photos.core.data.cleanup.SimilarShotSet
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.cleanup.BestShot
import com.nextcloud.photos.core.domain.cleanup.Cleanup
import com.nextcloud.photos.core.domain.cleanup.Duplicates
import com.nextcloud.photos.core.domain.cleanup.SimilarShots
import com.nextcloud.photos.core.model.FreeUpEstimate
import com.nextcloud.photos.core.testing.checkAccessibility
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

    private val series = listOf(
        SimilarShotSet(
            SimilarShots.Group(
                ids = listOf(20, 21, 22, 23),
                shots = listOf(listOf(20), listOf(21), listOf(22, 23)),
                best = 21,
                kept = listOf(21),
                others = listOf(20, 22, 23),
                bytes = 11 * mib,
                reasons = listOf(BestShot.Reason.SHARPEST, BestShot.Reason.WELL_EXPOSED),
                analysed = 3,
            ),
            listOf(
                item(20, "/InstantUpload/Camera/IMG_0020.jpg", 3 * mib),
                item(21, "/InstantUpload/Camera/IMG_0021.jpg", 4 * mib),
                item(22, "/InstantUpload/Camera/IMG_0022.jpg", 3 * mib),
                item(23, "/InstantUpload/Camera/IMG_0022.dng", 5 * mib, mime = "image/x-adobe-dng"),
            ).associateBy { it.fileId },
        ),
        SimilarShotSet(
            SimilarShots.Group(
                ids = listOf(30, 31),
                shots = listOf(listOf(30), listOf(31)),
                best = 31,
                kept = listOf(31),
                others = listOf(30),
                bytes = 2 * mib,
            ),
            listOf(
                item(30, "/Photos/Sunset/IMG_0030.jpg", 2 * mib),
                item(31, "/Photos/Sunset/IMG_0031.jpg", 2 * mib),
            ).associateBy { it.fileId },
        ),
    )
    private fun similar(chosen: Map<Long, Long> = emptyMap()) = series.map {
        SimilarReview(it, chosen[it.id] ?: it.group.best, userChose = it.id in chosen)
    }
    private val incomplete = SimilarStatus(SimilarCounts(total = 12_480, compared = 8_312))

    private val full = CleanUpUiState(
        duplicates = reviews(),
        candidates = candidates,
        similar = similar(),
        similarStatus = SimilarStatus(SimilarCounts(total = 12_480, compared = 12_480)),
        deviceSpace = DeviceSpace(48_300_000_000L, FreeUpEstimate(count = 1_234, bytes = 3_200_000_000L)),
    )
    private val empty = CleanUpUiState(emptyList(), emptyList(), similar = emptyList())

    private fun capture(darkTheme: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) { Surface { content() } }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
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
        CleanUpScreen(empty, images, CleanUpActions(), onBack = {})
    }

    @Test
    fun duplicates() = capture {
        DuplicatesScreen(full.copy(duplicates = reviews(mapOf("b" to 4L))), images, CleanUpActions(), onBack = {})
    }

    @Test
    fun duplicatesConfirm() = capture {
        val confirm = CleanUpDelete(
            listOf(sets[0].group.items[1]),
            albums = listOf("Summer 2024", "Family"),
            keep = KeepInAlbums(sets[0].group.items[0].fileId, listOf(1L, 2L)),
        )
        DuplicatesScreen(full.copy(confirm = confirm), images, CleanUpActions(), onBack = {})
    }

    /** The kept copy is shared with the user: it can't go into the albums instead. */
    @Test
    @Config(qualifiers = "+night")
    fun duplicatesConfirmSharedDark() = capture(darkTheme = true) {
        val confirm = CleanUpDelete(listOf(sets[0].group.items[1]), albums = listOf("Family"), keptShared = true)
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
        CandidatesScreen(CleanUpSection.SCREENSHOTS, empty, images, CleanUpActions(), onBack = {})
    }

    @Test
    fun similarShots() = capture {
        SimilarShotsScreen(full.copy(similarStatus = incomplete), images, CleanUpActions(), onBack = {})
    }

    @Test
    @Config(qualifiers = "+night")
    fun similarShotsChosenDark() = capture(darkTheme = true) {
        val state = full.copy(similar = similar(mapOf(20L to 22L)))
        SimilarShotsScreen(state, images, CleanUpActions(), onBack = {})
    }

    @Test
    fun similarShotsComparing() = capture {
        val state = empty.copy(similarStatus = incomplete.copy(running = SimilarProgress(done = 120, total = 4_168)))
        SimilarShotsScreen(state, images, CleanUpActions(), onBack = {})
    }

    @Test
    fun similarShotsNoneYet() = capture {
        SimilarShotsScreen(empty.copy(similarStatus = incomplete), images, CleanUpActions(), onBack = {})
    }

    /** "Find similar photos" off: the row says so; free-up cannot run here, so the phone's row has no size. */
    @Test
    fun overviewSimilarOff() = capture {
        val state = full.copy(
            similar = emptyList(),
            similarStatus = SimilarStatus(off = true),
            deviceSpace = DeviceSpace(48_300_000_000L),
        )
        CleanUpScreen(state, images, CleanUpActions(), onBack = {})
    }

    @Test
    fun similarShotsOff() = capture {
        SimilarShotsScreen(empty.copy(similarStatus = SimilarStatus(off = true)), images, CleanUpActions(), onBack = {})
    }

    private companion object {
        val COLORS = listOf(Color(0xFF7FA6C9), Color(0xFFC9A27F), Color(0xFF8FBF8F), Color(0xFFB59BD1))
    }
}
