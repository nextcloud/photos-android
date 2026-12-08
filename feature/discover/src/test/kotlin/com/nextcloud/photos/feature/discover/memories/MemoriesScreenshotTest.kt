/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.memories

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.memories.MemoriesSnapshot
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** Memories (SPEC §7.12): the Library's strip, the Memories screen and a memory's header. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class MemoriesScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val colors = listOf(Color(0xFF3E6D8E), Color(0xFFC9803B), Color(0xFF5B8C5A), Color(0xFF8E3E6D))

    private val covers = MemoryCovers { memory, _, modifier ->
        val color = colors[(memory.cover % colors.size).toInt()]
        Box(modifier.background(Brush.linearGradient(listOf(color.copy(alpha = 0.5f), color))))
    }

    private fun memory(id: String, kind: MemoryKind, first: LocalDate, last: LocalDate, cover: Long, count: Int) =
        Memory(id, kind, first, last, cover, items = (1L..count).toList())

    private val snapshot = MemoriesSnapshot(
        onThisDay = listOf(
            memory("years-1", MemoryKind.YearsAgo(1), LocalDate.of(2025, 12, 4), LocalDate.of(2025, 12, 9), 1, 23),
            memory("years-6", MemoryKind.YearsAgo(6), LocalDate.of(2020, 12, 7), LocalDate.of(2020, 12, 7), 2, 4),
        ),
        recap = memory(
            "recap-2026",
            MemoryKind.YearRecap(2026),
            LocalDate.of(2026, 1, 3),
            LocalDate.of(2026, 11, 28),
            3,
            60,
        ),
        trips = listOf(
            memory(
                "trip-2",
                MemoryKind.Trip(listOf("Lisbon", "Porto")),
                LocalDate.of(2026, 6, 1),
                LocalDate.of(2026, 6, 9),
                4,
                212,
            ),
            memory("trip-1", MemoryKind.Trip(emptyList()), LocalDate.of(2025, 3, 14), LocalDate.of(2025, 3, 16), 5, 31),
        ),
    )

    private fun content(darkTheme: Boolean, body: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent { PhotosTheme(darkTheme = darkTheme) { Surface { body() } } }
    }

    private fun strip(darkTheme: Boolean) = content(darkTheme) {
        MemoriesStrip(snapshot.strip, covers, MemoryCardActions(), onAll = {})
    }

    @Test
    fun strip() {
        strip(darkTheme = false)
        compose.onRoot().captureRoboImage()
    }

    @Test
    @Config(qualifiers = "+night")
    fun stripDark() {
        strip(darkTheme = true)
        compose.onRoot().captureRoboImage()
    }

    private fun screen(darkTheme: Boolean) = content(darkTheme) {
        MemoriesScreen(MemoriesUiState(snapshot, loaded = true), covers, MemoryCardActions(), onBack = {})
    }

    @Test
    fun memoriesScreen() {
        screen(darkTheme = false)
        compose.onRoot().captureRoboImage()
    }

    @Test
    @Config(qualifiers = "+night")
    fun memoriesScreenDark() {
        screen(darkTheme = true)
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun noMemoriesYet() {
        content(darkTheme = false) {
            MemoriesScreen(MemoriesUiState(MemoriesSnapshot(), loaded = true), covers, MemoryCardActions())
        }
        compose.onRoot().captureRoboImage()
    }

    private fun header(darkTheme: Boolean) = content(darkTheme) {
        Column { MemoryHeader(snapshot.trips[0], covers) }
    }

    @Test
    fun memoryHeader() {
        header(darkTheme = false)
        compose.onRoot().captureRoboImage()
    }

    @Test
    @Config(qualifiers = "+night")
    fun memoryHeaderDark() {
        header(darkTheme = true)
        compose.onRoot().captureRoboImage()
    }

    @Test
    fun cardsOpenAndTheStripLeadsToAllMemories() {
        val opened = mutableListOf<String>()
        var all = 0
        content(darkTheme = false) {
            MemoriesStrip(snapshot.strip, covers, MemoryCardActions(onOpen = { opened += it.id }), onAll = { all++ })
        }
        compose.onNodeWithContentDescription("1 year ago, Dec 4 – Dec 9, 2025, 23 items").performClick()
        assertEquals(listOf("years-1"), opened)
        assertEquals(0, all)
    }

    @Test
    fun tripsAreDescribedByTheirPlacesElseTheirDates() {
        content(darkTheme = false) {
            Column { snapshot.trips.forEach { MemoryCard(it, covers, MemoryCardActions()) } }
        }
        compose.onNodeWithContentDescription("Lisbon & Porto, Jun 1 – Jun 9, 2026, 212 items").assertExists()
        // A trip without places is titled by its dates, which are not repeated.
        compose.onNodeWithContentDescription("Mar 14 – Mar 16, 2025, 31 items").assertExists()
    }
}
