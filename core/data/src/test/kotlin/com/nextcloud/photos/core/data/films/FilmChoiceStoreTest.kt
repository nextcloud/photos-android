/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.films

import com.nextcloud.photos.core.domain.films.FilmScore
import com.nextcloud.photos.core.model.FilmChoice
import com.nextcloud.photos.core.model.FilmSoundtrack
import com.nextcloud.photos.core.model.FilmStyle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FilmChoiceStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var now = 978_307_200_000L + 1_000_000L

    private fun store(file: File = File(folder.root, "choices.json")) = FilmChoiceStore(file) { now }

    @Test
    fun withoutAChoiceTheUsersMusicElseTheStylesScore() = runTest {
        val store = store()
        assertEquals(
            FilmChoice(FilmStyle.CINEMATIC, FilmSoundtrack.STYLE),
            store.choice("years-1", hasOwnMusic = false),
        )
        assertEquals(FilmChoice(FilmStyle.CINEMATIC, FilmSoundtrack.MINE), store.choice("years-1", hasOwnMusic = true))
    }

    @Test
    fun aChoiceIsRememberedPerMemoryInTheIosFormat() = runTest {
        val file = File(folder.root, "choices.json")
        store(file).save("trip-1", FilmChoice(FilmStyle.SUPER_EIGHT, FilmSoundtrack.NONE))
        assertEquals(FilmChoice(FilmStyle.SUPER_EIGHT, FilmSoundtrack.NONE), store(file).choice("trip-1", false))
        val entry = Json.parseToJsonElement(file.readText()).jsonObject.getValue("trip-1").jsonObject
        val choice = entry.getValue("choice") as JsonObject
        assertEquals("superEight", choice.getValue("style").jsonPrimitive.content)
        assertEquals("none", choice.getValue("soundtrack").jsonPrimitive.content)
        // Seconds since 2001, as Foundation's Date.
        assertEquals(1_000.0, entry.getValue("used").jsonPrimitive.double, 1e-9)
    }

    @Test
    fun theUsersMusicRemovedSinceGivesTheStylesScore() = runTest {
        val store = store()
        store.save("recap-2025", FilmChoice(FilmStyle.CALM, FilmSoundtrack.MINE))
        assertEquals(FilmChoice(FilmStyle.CALM, FilmSoundtrack.STYLE), store.choice("recap-2025", hasOwnMusic = false))
    }

    @Test
    fun theOldestChoicesAreLetGo() = runTest {
        val store = store()
        repeat(FilmChoiceStore.LIMIT + 1) {
            now += 1_000
            store.save("m$it", FilmChoice(FilmStyle.UPBEAT, FilmSoundtrack.STYLE))
        }
        assertEquals(FilmStyle.CINEMATIC, store.choice("m0", false).style)
        assertEquals(FilmStyle.UPBEAT, store.choice("m1", false).style)
    }

    @Test
    fun aBrokenFileIsNoChoice() = runTest {
        val file = File(folder.root, "choices.json").apply { writeText("{") }
        assertEquals(FilmStyle.CINEMATIC, store(file).choice("x", false).style)
    }

    @Test
    fun theScoreIsMadeOnceAndKept() = runTest {
        val files = FilmScoreFiles(File(folder.root, "scores"))
        assertNull(files.existing(FilmScore.Mood.AMBIENT))
        val made = files.file(FilmScore.Mood.AMBIENT)
        assertNotNull(made)
        assertEquals("ambient-v1.wav", made!!.name)
        assertEquals(made, files.existing(FilmScore.Mood.AMBIENT))
        assertEquals(made.length(), files.file(FilmScore.Mood.AMBIENT)!!.length())
    }
}
