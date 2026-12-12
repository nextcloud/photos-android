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
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.extras.WeeklyPromptConfig
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.extras.WeeklyPrompts
import com.nextcloud.photos.core.domain.memories.BirthdayMemory
import com.nextcloud.photos.core.domain.memories.MemoriesSnapshot
import com.nextcloud.photos.core.domain.places.GeoCoordinate
import com.nextcloud.photos.core.domain.places.ThenAndNowSpot
import com.nextcloud.photos.core.model.ContactBirthday
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.model.Memory
import com.nextcloud.photos.core.model.MemoryKind
import com.nextcloud.photos.core.model.Person
import com.nextcloud.photos.core.model.PersonBirthday
import com.nextcloud.photos.core.model.PersonCover
import com.nextcloud.photos.core.model.TimelineEntry
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.feature.discover.people.PersonCovers
import com.nextcloud.photos.feature.discover.people.ThroughTheYearsRow
import com.nextcloud.photos.feature.discover.people.ThroughTheYearsRowState
import com.nextcloud.photos.feature.discover.places.PlaceCovers
import com.nextcloud.photos.feature.discover.places.ThenAndNowRow
import com.nextcloud.photos.feature.discover.places.ThenAndNowUiState
import com.nextcloud.photos.feature.discover.prompts.PromptWeekUi
import com.nextcloud.photos.feature.discover.prompts.WeeklyPromptActions
import com.nextcloud.photos.feature.discover.prompts.WeeklyPromptCard
import com.nextcloud.photos.feature.discover.prompts.WeeklyPromptUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek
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
        compose.checkAccessibility()
    }

    @Test
    @Config(qualifiers = "+night")
    fun stripDark() {
        strip(darkTheme = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /**
     * In December the year's review leads the strip (as iOS), and its recap gives way to it; the card opens the
     * review.
     */
    @Test
    fun stripInDecemberLeadsWithTheReview() {
        val state = MemoriesUiState(snapshot, loaded = true, today = LocalDate.of(2026, 12, 11))
        assertEquals(2026, state.seasonalYear)
        assertTrue(state.strip.none { it.kind == MemoryKind.YearRecap(2026) })
        val opened = mutableListOf<Int>()
        content(darkTheme = false) {
            MemoriesStrip(
                state.strip,
                covers,
                MemoryCardActions(),
                onAll = {},
                seasonalYear = state.seasonalYear,
                onOpenYear = { opened += it },
            )
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithContentDescription("2026 in review").performClick()
        assertEquals(listOf(2026), opened)
    }

    /** In January the year just ended; in other months, or without a review of that year, no card. */
    @Test
    fun theReviewCardOnlyAroundNewYear() {
        val january = MemoriesUiState(snapshot, loaded = true, today = LocalDate.of(2027, 1, 20))
        assertEquals(2026, january.seasonalYear)
        assertNull(MemoriesUiState(snapshot, loaded = true, today = LocalDate.of(2026, 11, 30)).seasonalYear)
        assertNull(MemoriesUiState(snapshot, loaded = true, today = LocalDate.of(2026, 1, 5)).seasonalYear)
        assertNull(january.copy(showInLibrary = false).seasonalYear)
        assertTrue(
            MemoriesUiState(snapshot, loaded = true, today = LocalDate.of(2026, 11, 30)).strip.any {
                it.kind == MemoryKind.YearRecap(2026)
            },
        )
    }

    private fun screen(darkTheme: Boolean) = content(darkTheme) {
        MemoriesScreen(MemoriesUiState(snapshot, loaded = true), covers, MemoryCardActions(), onBack = {})
    }

    @Test
    fun memoriesScreen() {
        screen(darkTheme = false)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** Font scale 200 % (SPEC §6.5). */
    @Test
    @Config(fontScale = 2.0f)
    fun memoriesScreenLargeFont() {
        screen(darkTheme = false)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    @Config(qualifiers = "+night")
    fun memoriesScreenDark() {
        screen(darkTheme = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** The "Then and now" row after the trips (as iOS), its "See all" and a spot opening. */
    @Test
    fun thenAndNowRow() {
        val placeCovers = PlaceCovers { fileId, _, _, modifier ->
            val color = colors[(fileId % colors.size).toInt()]
            Box(modifier.background(Brush.linearGradient(listOf(color.copy(alpha = 0.5f), color))))
        }
        val spots = listOf("Lisbon" to listOf(2014, 2025), "Rome" to listOf(2011, 2022)).map { (name, years) ->
            ThenAndNowSpot(
                "spot-$name",
                GeoCoordinate(38.7, -9.1),
                name,
                null,
                years.map { ThenAndNowSpot.Year(it, listOf(it * 10L)) },
            )
        }
        val opened = mutableListOf<String>()
        var seeAll = 0
        content(darkTheme = false) {
            MemoriesScreen(
                MemoriesUiState(snapshot, loaded = true),
                covers,
                MemoryCardActions(),
                onBack = {},
                thenAndNow = {
                    ThenAndNowRow(
                        ThenAndNowUiState(loaded = true, spots = spots),
                        placeCovers,
                        onOpenSpot = { opened += it },
                        onSeeAll = { seeAll++ },
                        modifier = Modifier.padding(top = 16.dp),
                    )
                },
            )
        }
        compose.onNode(hasScrollToKeyAction()).performScrollToKey("then-and-now")
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("See all").performClick()
        compose.onNodeWithText("Rome · 2011 · 2022").performClick()
        assertEquals(1, seeAll)
        assertEquals(listOf("spot-Rome"), opened)
    }

    /** "Through the years" after Then and now (as iOS): the named people; without Recognize, what is needed. */
    @Test
    fun throughTheYearsRow() {
        val faces = PersonCovers { cover, _, modifier ->
            val color = colors[(cover.fileId % colors.size).toInt()]
            Box(modifier.background(Brush.linearGradient(listOf(color.copy(alpha = 0.5f), color))))
        }
        val people = listOf("Anna", "Ben", "Clara").mapIndexed { index, name ->
            Person(index + 1L, name, count = 40 - index, cover = PersonCover(index + 1L, "e"))
        }
        val opened = mutableListOf<String>()
        content(darkTheme = false) {
            Column {
                ThroughTheYearsRow(
                    ThroughTheYearsRowState(loaded = true, recognize = true, people = people),
                    faces,
                    onOpen = { opened += it },
                    modifier = Modifier.padding(16.dp),
                )
                ThroughTheYearsRow(ThroughTheYearsRowState(loaded = true), faces, {}, Modifier.padding(16.dp))
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithContentDescription("Ben, Through the years").performClick()
        assertEquals(listOf("Ben"), opened)
    }

    private fun entry(id: Long) = TimelineEntry(
        fileId = id,
        captureTime = 1_764_300_000L + id,
        kind = MediaKind.IMAGE,
        mimeType = "image/jpeg",
        etag = "e$id",
        width = 4000,
        height = 3000,
        favorite = false,
        isLivePhoto = false,
        blurHash = null,
    )

    private val thumbnails = PlaceCovers { fileId, _, _, modifier ->
        val colors = listOf(Color(0xFF3E6D8E), Color(0xFFC9803B), Color(0xFF5B8C5A))
        Box(modifier.background(Brush.linearGradient(listOf(colors[(fileId % colors.size).toInt()], Color.White))))
    }

    /** The weekly photo prompt at the top of Memories (SPEC §8): this week's theme with two photos added. */
    @Test
    fun weeklyPrompt() {
        val week = PromptWeekUi(
            prompt = WeeklyPrompts.prompt(LocalDate.of(2026, 11, 25), DayOfWeek.MONDAY),
            title = "Hands",
            hint = "Hands at work, at rest, holding on.",
            albumName = "Prompt: Hands",
            albumId = 7,
            photos = listOf(entry(1), entry(2)),
        )
        content(darkTheme = false) {
            MemoriesScreen(
                MemoriesUiState(snapshot, loaded = true),
                covers,
                MemoryCardActions(),
                prompt = {
                    WeeklyPromptCard(
                        WeeklyPromptUiState(config = WeeklyPromptConfig(enabled = true), current = week),
                        thumbnails,
                        WeeklyPromptActions(onOpenAlbum = {}),
                    )
                },
            )
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    /** While prompts are off: the invitation. */
    @Test
    fun weeklyPromptInvitation() {
        content(darkTheme = false) {
            WeeklyPromptCard(WeeklyPromptUiState(), thumbnails, WeeklyPromptActions())
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    private val birthdaySnapshot = MemoriesSnapshot(
        birthdays = listOf(
            BirthdayMemory(
                PersonBirthday("Anna", ContactBirthday("a", "Anna Schmidt", "Anna", month = 12, day = 11, year = 2018)),
                memory(
                    "birthday-a",
                    MemoryKind.Birthday("Anna"),
                    LocalDate.of(2023, 12, 9),
                    LocalDate.of(2025, 12, 12),
                    1,
                    14,
                ),
            ),
            BirthdayMemory(
                PersonBirthday("Ben", ContactBirthday("b", "Ben Weber", "Ben", month = 3, day = 2)),
                memory(
                    "birthday-b",
                    MemoryKind.Birthday("Ben"),
                    LocalDate.of(2024, 3, 1),
                    LocalDate.of(2025, 3, 4),
                    2,
                    6,
                ),
            ),
        ),
    )

    private fun birthdays(darkTheme: Boolean, onOpen: (Memory) -> Unit = {}) = content(darkTheme) {
        MemoriesScreen(
            MemoriesUiState(birthdaySnapshot, loaded = true, today = LocalDate.of(2026, 12, 11)),
            covers,
            MemoryCardActions(onOpen = onOpen),
            onBack = {},
        )
    }

    /** People's birthdays from Contacts (as iOS §22.3): "Anna turns 8 today" on the day, then the Birthdays section. */
    @Test
    fun birthdays() {
        var opened: Memory? = null
        birthdays(darkTheme = false) { opened = it }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
        compose.onNodeWithText("Anna turns 8 today").performClick()
        assertEquals("birthday-a", opened?.id)
    }

    @Test
    @Config(qualifiers = "+night")
    fun birthdaysDark() {
        birthdays(darkTheme = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun noMemoriesYet() {
        content(darkTheme = false) {
            MemoriesScreen(MemoriesUiState(MemoriesSnapshot(), loaded = true), covers, MemoryCardActions())
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    private fun header(darkTheme: Boolean) = content(darkTheme) {
        Column { MemoryHeader(snapshot.trips[0], covers) }
    }

    @Test
    fun memoryHeader() {
        header(darkTheme = false)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    @Config(qualifiers = "+night")
    fun memoryHeaderDark() {
        header(darkTheme = true)
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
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
