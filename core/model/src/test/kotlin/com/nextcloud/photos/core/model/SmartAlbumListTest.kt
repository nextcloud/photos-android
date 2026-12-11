/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The smart albums file shared with iOS (SR-5, iOS `SyncedList` and `SmartAlbumDefinition`). */
class SmartAlbumListTest {
    /** As the iOS app writes it, with a condition and a field this version does not know. */
    private val ios = """
        {
          "items" : [
            {
              "id" : "A1B2",
              "modifiedAt" : 1700000000.5,
              "name" : "Lisbon trips",
              "rule" : {
                "all" : [
                  { "any" : [ { "type" : "place", "value" : "Lisbon" }, { "type" : "place", "value" : "Porto" } ] },
                  { "type" : "dateRange", "start" : 1672531200, "end" : 1704067200 },
                  { "not" : { "type" : "mediaType", "value" : "video" } },
                  { "type" : "focalLength", "min" : 10, "max" : 35 }
                ]
              },
              "sort" : "oldestFirst",
              "limit" : 50,
              "color" : "blue"
            },
            { "id" : "GONE", "modifiedAt" : 1700000000, "name" : "Old", "rule" : { "all" : [] }, "deleted" : true }
          ],
          "version" : 1,
          "future" : true
        }
    """.trimIndent()

    @Test
    fun readsTheIosFile() {
        val list = SmartAlbumList.decode(ios)!!
        val album = list.live.single()
        assertEquals("Lisbon trips", album.name)
        assertFalse(album.newestFirst)
        assertEquals(50, album.limit)
        val rule = album.rule as SmartRule.All
        assertEquals(
            SmartRule.AnyOf(
                listOf(SmartCondition.Place("Lisbon"), SmartCondition.Place("Porto")).map(SmartRule::Condition),
            ),
            rule.rules[0],
        )
        assertEquals(SmartRule.Condition(SmartCondition.DateRange(1672531200.0, 1704067200.0)), rule.rules[1])
        assertEquals(SmartRule.Not(SmartRule.Condition(SmartCondition.MediaType("video"))), rule.rules[2])
        assertEquals(SmartRule.Condition(SmartCondition.FocalLength(10.0, 35.0)), rule.rules[3])
        assertTrue(list.albums.last().deleted)
    }

    /** Ratings and flags as iOS writes them (`SmartCondition.rating(atLeast:)`, `.flag(CullingFlag)`). */
    @Test
    fun ratingAndFlagConditionsAsIos() {
        val rating = buildJsonObject {
            put("type", "rating")
            put("min", 4)
        }
        val flag = buildJsonObject {
            put("type", "flag")
            put("value", "reject")
        }
        assertEquals(SmartCondition.Rating(4), SmartCondition.fromJson(rating))
        assertEquals(SmartCondition.Flag(CullingFlag.REJECT), SmartCondition.fromJson(flag))
        assertEquals(rating, SmartCondition.Rating(4).toJson())
        assertEquals(flag, SmartCondition.Flag(CullingFlag.REJECT).toJson())
        assertEquals(
            SmartCondition.Flag(CullingFlag.NONE).toJson(),
            buildJsonObject {
                put("type", "flag")
                put("value", "none")
            },
        )
    }

    /** Camera conditions as iOS writes them (`.camera`, `.lens`, `.focalLength`, `.aperture`, `.iso`). */
    @Test
    fun cameraConditionsAsIos() {
        val camera = buildJsonObject {
            put("type", "camera")
            put("value", "X100V")
        }
        val aperture = buildJsonObject {
            put("type", "aperture")
            put("max", 2.8)
        }
        val iso = buildJsonObject {
            put("type", "iso")
            put("min", 100)
            put("max", 400)
        }
        assertEquals(SmartCondition.Camera("X100V"), SmartCondition.fromJson(camera))
        assertEquals(
            SmartCondition.Lens("RF50"),
            SmartCondition.fromJson(SmartCondition.Lens("RF50").toJson().jsonObject),
        )
        assertEquals(SmartCondition.Aperture(null, 2.8), SmartCondition.fromJson(aperture))
        assertEquals(SmartCondition.Iso(100.0, 400.0), SmartCondition.fromJson(iso))
        assertEquals(camera, SmartCondition.Camera("X100V").toJson())
        assertEquals(aperture, SmartCondition.Aperture(null, 2.8).toJson())
        // Whole numbers without a fraction, as Swift writes them.
        assertEquals(iso, SmartCondition.Iso(100.0, 400.0).toJson())
        // A kind of a newer version is kept as written.
        val future = buildJsonObject {
            put("type", "shutter")
            put("max", 0.01)
        }
        assertEquals(SmartCondition.Unsupported(future), SmartCondition.fromJson(future))
    }

    @Test
    fun writingKeepsWhatThisVersionDoesNotKnow() {
        val list = SmartAlbumList.decode(ios)!!
        val written = Json.parseToJsonElement(list.encode()).jsonObject
        assertEquals(JsonPrimitive(true), written["future"])
        val album = written["items"]!!.jsonArray[0].jsonObject
        assertEquals(JsonPrimitive("blue"), album["color"])
        val original = Json.parseToJsonElement(ios).jsonObject["items"]!!.jsonArray[0].jsonObject
        assertEquals(original["rule"], album["rule"])
        val renamed = list.live.single().renamed("Portugal", 1700000100.0)
        assertEquals(JsonPrimitive("blue"), renamed.raw["color"])
        assertEquals(original["rule"], renamed.raw["rule"])
    }

    @Test
    fun ruleJsonRoundTrips() {
        val rule = SmartRule.All(
            listOf(
                SmartRule.Condition(SmartCondition.Person("Anna")),
                SmartRule.AnyOf(
                    listOf(
                        SmartRule.Condition(SmartCondition.Tag("Beach")),
                        SmartRule.Condition(SmartCondition.Favorite),
                    ),
                ),
                SmartRule.Condition(SmartCondition.WithinLastDays(30)),
                SmartRule.Condition(SmartCondition.Text("tram")),
            ),
        )
        assertEquals(rule, SmartRule.fromJson(rule.toJson()))
        assertEquals("""{"type":"person","value":"Anna"}""", SmartCondition.Person("Anna").toJson().toString())
    }

    @Test
    fun mergeTakesTheNewerRecordAndKeepsTombstones() {
        val rule = SmartRule.All(emptyList())
        val a = SmartAlbum.create("A", rule, 100.0, id = "a")
        val b = SmartAlbum.create("B", rule, 100.0, id = "b")
        val mine = SmartAlbumList(listOf(a.renamed("A2", 200.0), b))
        val theirs = SmartAlbumList(listOf(a, b.deleted(150.0), SmartAlbum.create("C", rule, 120.0, id = "c")))
        val merged = mine.merged(theirs, nowSeconds = 300.0)
        assertEquals(listOf("A", "B", "C"), merged.albums.map { it.id })
        assertEquals(listOf("A2", "C"), merged.live.map { it.name })
        // Merging is commutative.
        assertEquals(merged.albums.toSet(), theirs.merged(mine, 300.0).albums.toSet())
        // Old tombstones are dropped.
        assertEquals(
            listOf("A", "C"),
            merged.merged(SmartAlbumList(), 150.0 + SmartAlbumList.TOMBSTONE_LIFETIME_S + 1).albums.map {
                it.id
            },
        )
    }

    @Test
    fun aStampIsAlwaysNewerThanTheLastChange() {
        val list = SmartAlbumList(listOf(SmartAlbum.create("A", SmartRule.All(emptyList()), 500.0, id = "a")))
        assertEquals(500.001, list.stamp("A", 400.0), 1e-9)
        assertEquals(600.0, list.stamp("A", 600.0), 1e-9)
    }

    @Test
    fun aFileThatIsNoListIsLeftAlone() {
        assertNull(SmartAlbumList.decode("not json"))
        assertNull(SmartAlbumList.decode("""{"items": 3}"""))
        assertEquals(emptyList<SmartAlbum>(), SmartAlbumList.decode("{}")!!.albums)
        assertEquals(1, SmartAlbumList.decode("""{"items":[{"name":"no id"},{"id":"x"}]}""")!!.albums.size)
        assertTrue(JsonObject(emptyMap()) == SmartAlbumList.decode("""{"items":[]}""")!!.extra)
    }
}
