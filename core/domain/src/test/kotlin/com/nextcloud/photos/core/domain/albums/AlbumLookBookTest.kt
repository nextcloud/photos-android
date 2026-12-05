/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.albums

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The shared covers file (SPEC §11), with the cases of photos-apple `LookTests`. */
class AlbumLookBookTest {
    private val early = Instant.parse("2026-11-20T10:00:00Z")
    private val late = Instant.parse("2026-11-25T10:00:00Z")

    @Test
    fun laterChoiceWinsAlbumByAlbum() {
        val ours = AlbumLookBook()
            .with("own:A", AlbumLook(cover = 1, effect = "depth", updated = late))
            .with("own:B", AlbumLook(cover = 2, effect = "still", updated = early))
        val theirs = AlbumLookBook()
            .with("own:A", AlbumLook(cover = 9, updated = early))
            .with("own:B", AlbumLook(cover = 8, effect = "depth", updated = late))
            .with("shared:C (anna)", AlbumLook(cover = 7, updated = early))
        val merged = ours.merged(theirs)
        assertEquals(1L, merged.look("own:A")?.cover)
        assertEquals(8L, merged.look("own:B")?.cover)
        assertEquals(7L, merged.look("shared:C (anna)")?.cover)
        assertEquals(merged, theirs.merged(ours))
    }

    @Test
    fun aTieKeepsOurChoice() {
        val ours = AlbumLookBook().with("own:A", AlbumLook(cover = 1, updated = late))
        val theirs = AlbumLookBook().with("own:A", AlbumLook(cover = 2, updated = late))
        assertEquals(1L, ours.merged(theirs).look("own:A")?.cover)
    }

    @Test
    fun aResetIsKeptSoItReachesOtherDevices() {
        val book = AlbumLookBook().choose("own:A", 1, early)
        val reset = book.choose("own:A", null, late)
        assertNull(reset.look("own:A"))
        assertNull(book.merged(reset).look("own:A"))
        assertEquals(late, reset.albums["own:A"]?.updated)
    }

    @Test
    fun choosingKeepsTheIosEffect() {
        val book = AlbumLookBook().with("own:A", AlbumLook(cover = 1, effect = "depth", updated = early))
        val chosen = book.choose("own:A", 5, Instant.parse("2026-12-05T10:00:00.789Z"))
        assertEquals(
            AlbumLook(cover = 5, effect = "depth", updated = Instant.parse("2026-12-05T10:00:00Z")),
            chosen.look("own:A"),
        )
    }

    @Test
    fun renameMovesTheChoice() {
        val book = AlbumLookBook().with("own:Old", AlbumLook(cover = 5, effect = "depth", updated = early))
            .rename("own:Old", "own:New", late)
        assertEquals(5L, book.look("own:New")?.cover)
        assertEquals("depth", book.look("own:New")?.effect)
        assertNull(book.look("own:Old"))
        assertEquals(late, book.albums["own:Old"]?.updated)
    }

    @Test
    fun fileRoundTripsWithStableBytesAndSortedKeys() {
        val book = AlbumLookBook()
            .with("own:B", AlbumLook(cover = 5, effect = "depth", updated = early))
            .with("own:A", AlbumLook(effect = "still", updated = late))
        val text = book.encode()
        assertEquals(book, AlbumLookBook.decode(text))
        assertEquals(text, AlbumLookBook.decode(text)?.encode())
        assertTrue(text.indexOf("own:A") < text.indexOf("own:B"))
        // Swift's .iso8601 date strategy: whole seconds with Z
        assertTrue("\"updated\": \"2026-11-20T10:00:00Z\"" in text)
        val entry = Json.parseToJsonElement(text).jsonObject["albums"]!!.jsonObject["own:B"]!!.jsonObject
        assertEquals("5", entry["cover"]!!.jsonPrimitive.content)
        assertEquals(setOf("cover", "effect", "updated"), entry.keys)
        assertNull(Json.parseToJsonElement(text).jsonObject["albums"]!!.jsonObject["own:A"]!!.jsonObject["cover"])
    }

    @Test
    fun unknownFieldsAreKeptWhenWriting() {
        val json = """
            {"version": 3, "future": {"x": [1, 2]}, "albums": {
              "own:A": {"cover": 4, "effect": "sparkles", "updated": "2026-11-25T10:00:00Z", "extra": 1},
              "own:B": {"effect": "depth"}
            }}
        """.trimIndent()
        val book = checkNotNull(AlbumLookBook.decode(json))
        assertEquals(3, book.version)
        assertEquals(AlbumLook.AUTOMATIC, AlbumLook().effect)
        assertEquals("sparkles", book.look("own:A")?.effect)
        assertEquals(Instant.EPOCH, book.albums["own:B"]?.updated)

        val written = Json.parseToJsonElement(book.choose("own:A", 9, late).encode()).jsonObject
        assertEquals("3", written["version"]!!.jsonPrimitive.content)
        assertEquals(Json.parseToJsonElement("""{"x": [1, 2]}"""), written["future"])
        val a = written["albums"]!!.jsonObject["own:A"]!!.jsonObject
        assertEquals("9", a["cover"]!!.jsonPrimitive.content)
        assertEquals("sparkles", a["effect"]!!.jsonPrimitive.content)
        assertEquals("1", a["extra"]!!.jsonPrimitive.content)
        assertEquals("depth", written["albums"]!!.jsonObject["own:B"]!!.jsonObject["effect"]!!.jsonPrimitive.content)
    }

    @Test
    fun mergeKeepsUnknownTopLevelFieldsOfBoth() {
        val ours = checkNotNull(AlbumLookBook.decode("""{"version":1,"albums":{},"mine":1}"""))
        val theirs = checkNotNull(AlbumLookBook.decode("""{"version":2,"albums":{},"theirs":true}"""))
        val merged = Json.parseToJsonElement(ours.merged(theirs).encode()).jsonObject
        assertEquals(setOf("albums", "mine", "theirs", "version"), merged.keys)
        assertEquals("2", merged["version"]!!.jsonPrimitive.content)
    }

    @Test
    fun readsTheIosFileAndRejectsWhatIsNotOne() {
        val ios = """
            {
              "albums" : {
                "own:Lisbon 2025" : {
                  "cover" : 4711,
                  "effect" : "depth",
                  "updated" : "2026-11-25T10:00:00Z"
                }
              },
              "version" : 1
            }
        """.trimIndent()
        assertEquals(
            AlbumLook(4711, "depth", late),
            AlbumLookBook.decode(ios)?.look(AlbumLookBook.ownKey("Lisbon 2025")),
        )
        assertEquals(AlbumLookBook(), AlbumLookBook.decode("{}"))
        assertNull(AlbumLookBook.decode("not json"))
        assertNull(AlbumLookBook.decode("[]"))
        assertNull(AlbumLookBook.decode("""{"albums": 3}"""))
        assertEquals(JsonObject(emptyMap()), AlbumLook().extra)
    }
}
