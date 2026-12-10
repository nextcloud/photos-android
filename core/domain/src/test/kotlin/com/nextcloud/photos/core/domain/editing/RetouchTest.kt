/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The Erase tool's strokes in the recipe and where a brushed point lies on the original (iOS `InpaintingTests`). */
class RetouchTest {
    private val brush = RetouchStroke.brush(0.05, listOf(RetouchPoint(0.4, 0.5), RetouchPoint(0.6, 0.5)))

    private fun area(): RetouchStroke {
        val mask = ByteArray(40 * 30)
        for (y in 10 until 20) for (x in 5 until 15) mask[y * 40 + x] = -1
        return RetouchStroke.areaOf(mask, 40, 30)!!
    }

    private fun decode(text: String) = EditRecipe.decodeOrNull(text)!!

    @Test
    fun strokesRoundTripInTheRecipe() {
        val recipe = EditRecipe(
            edits = PhotoEdits(retouch = listOf(brush, area())),
            updatedAt = Instant.ofEpochSecond(1_800_000_000),
        )
        val text = recipe.encode()
        val decoded = decode(text)
        assertEquals(recipe.edits, decoded.edits)
        assertEquals(2, decoded.version)
        assertFalse(decoded.isIdentity)
        assertTrue(text.contains("\"retouch\"") && text.contains("\"runs\""))
        // Written again unchanged, it is the same file.
        assertEquals(text, decoded.encode())
    }

    /** Removals need version 2 and belong to one photo: presets and Copy Edits leave them out, Paste keeps the own. */
    @Test
    fun strokesAreVersion2AndNotPartOfALook() {
        val recipe = EditRecipe(PhotoEdits(retouch = listOf(brush)).with(Adjustment.EXPOSURE, 0.5))
        assertEquals(2, recipe.requiredVersion)
        assertEquals(listOf(brush), decode(recipe.encode()).edits.retouch)
        assertTrue(recipe.look.edits.retouch.isEmpty())
        assertFalse(recipe.look.toJson().containsKey("retouch"))
        val other = EditRecipe(PhotoEdits(retouch = listOf(area())))
        val pasted = decode(other.encode()).withLook(recipe.look)
        assertEquals(other.edits.retouch, pasted.edits.retouch)
        assertEquals(other.edits.retouch, decode(pasted.encode()).edits.retouch)
        assertEquals(1, EditRecipe(recipe.edits.copy(retouch = emptyList())).requiredVersion)
    }

    @Test
    fun noStrokesIsNoEditAndIsNotWritten() {
        val recipe = EditRecipe(PhotoEdits(retouch = emptyList()))
        assertTrue(recipe.isIdentity)
        assertFalse(recipe.encode().contains("retouch"))
        val read = decode("""{ "format": "nextcloud-photos-edit", "version": 2, "retouch": { "strokes": [] } }""")
        assertTrue(read.isIdentity)
        assertFalse(read.encode().contains("retouch"))
    }

    /** A newer app's stroke kind, or a broken stroke, is skipped; the others are still removed. */
    @Test
    fun unknownAndBrokenStrokesAreSkipped() {
        val recipe = decode(
            """
            { "format": "nextcloud-photos-edit", "version": 1, "retouch": { "strokes": [
              { "lasso": { "points": [[0, 0]] } },
              { "area": { "width": 2, "height": 2, "runs": [1, 5] } },
              { "brush": { "radius": 0.02, "points": [[0.5, 0.5], [2, -1]] } } ] } }
            """.trimIndent(),
        )
        assertEquals(
            listOf(RetouchStroke.Brush(0.02, listOf(RetouchPoint(0.5, 0.5), RetouchPoint(1.0, 0.0)))),
            recipe.edits.retouch,
        )
        // Unchanged, the newer app's stroke stays in the file; a change writes the strokes this app knows.
        assertTrue(recipe.encode().contains("lasso"))
        val changed = recipe.edited(recipe.edits.copy(retouch = recipe.edits.retouch + brush), Instant.EPOCH)
        assertFalse(changed.encode().contains("lasso"))
        assertEquals(2, decode(changed.encode()).edits.retouch.size)
    }

    @Test
    fun areasAreSmallRunLengthsOfTheMask() {
        val mask = ByteArray(1000 * 500)
        for (y in 100 until 200) for (x in 300 until 500) mask[y * 1000 + x] = 200.toByte()
        val area = RetouchStroke.areaOf(mask, 1000, 500)!!
        assertEquals(RetouchStroke.MAX_SIDE, area.width)
        assertEquals(96, area.height)
        assertEquals(1 + 2 * 20, area.runs.size)
        val bounds = area.cellBounds!!
        assertEquals(0.3, bounds.left, 0.01)
        assertEquals(0.5, bounds.right, 0.01)
        assertEquals(0.2, bounds.top, 0.02)
        assertEquals(0.4, bounds.bottom, 0.02)
        assertNull(RetouchStroke.areaOf(ByteArray(100), 10, 10))
        assertNull(RetouchStroke.Area(2, 2, listOf(1, 2)).cells)
    }

    @Test
    fun strokesAreStoredRounded() {
        val stroke = RetouchStroke.brush(0.0123456789, listOf(RetouchPoint(1.0 / 3, 2.0 / 3)))
        assertEquals(0.01235, stroke.radius, 0.0)
        assertEquals(0.33333, stroke.points[0].x, 0.0)
        assertEquals("""{"brush":{"points":[[0.33333,0.66667]],"radius":0.01235}}""", stroke.toJson().toString())
        assertEquals(
            """{"area":{"grow":0.006,"height":1,"runs":[0,1],"width":1}}""",
            RetouchStroke.area(1, 1, listOf(0, 1), 0.006).toJson().toString(),
        )
    }

    /** The iOS app's example (EDIT-FORMAT §4.9) reads as written. */
    @Test
    fun readsTheFormatsExample() {
        val recipe = decode(
            """
            { "format": "nextcloud-photos-edit", "version": 2, "updatedAt": "2026-05-01T10:00:00Z",
              "retouch": { "strokes": [
                { "brush": { "radius": 0.02, "points": [[0.412, 0.533], [0.418, 0.54]] } },
                { "area": { "width": 4, "height": 2, "runs": [1, 2, 3, 2], "grow": 0.006 } } ] } }
            """.trimIndent(),
        )
        val (first, second) = recipe.edits.retouch
        assertEquals(RetouchStroke.Brush(0.02, listOf(RetouchPoint(0.412, 0.533), RetouchPoint(0.418, 0.54))), first)
        second as RetouchStroke.Area
        assertEquals(0.006, second.grow, 0.0)
        assertEquals(listOf(0, -1, -1, 0, 0, 0, -1, -1), second.cells!!.map { it.toInt() })
    }

    private val geometries: List<PhotoEdits>
        get() {
            val everything = PhotoEdits(straighten = 7.0).rotated(true).flipped()
                .copy(crop = CropRect(0.15, 0.05, 0.7, 0.8))
            return listOf(
                PhotoEdits(),
                PhotoEdits().rotated(true),
                PhotoEdits().flipped().rotated(false),
                PhotoEdits(straighten = 7.0),
                PhotoEdits(crop = CropRect(0.1, 0.2, 0.6, 0.7)),
                everything,
                PhotoEdits(aspect = CropAspect.SQUARE),
            )
        }

    /** A point of the original is found again from where the geometry puts it. */
    @Test
    fun pointsFollowTheEditorsGeometry() {
        val point = RetouchPoint(0.45, 0.4)
        geometries.forEach { edits ->
            val edited = RetouchGeometry.editedPoint(point, edits, 400, 300)
            val back = RetouchGeometry.originalPoint(edited.x, edited.y, edits, 400, 300)
            assertNotNull("$edits", back)
            assertEquals("$edits", point.x, back!!.x, 1e-6)
            assertEquals("$edits", point.y, back.y, 1e-6)
        }
        // A quarter turn clockwise: the edited picture's top left is the original's bottom left.
        val corner = RetouchGeometry.originalPoint(0.0, 0.0, PhotoEdits(rotation = 1), 400, 300)!!
        assertEquals(0.0, corner.x, 1e-9)
        assertEquals(1.0, corner.y, 1e-9)
    }

    @Test
    fun pointsCutOffByTheCropAreNotOnThePicture() {
        assertNotNull(RetouchGeometry.originalPoint(0.0, 0.0, PhotoEdits(straighten = 20.0), 400, 300))
        assertNull(RetouchGeometry.originalPoint(-0.5, 0.5, PhotoEdits(), 4, 3))
    }

    @Test
    fun resettingTheGeometryKeepsTheRemovals() {
        val edits = PhotoEdits(rotation = 1, retouch = listOf(brush)).with(Adjustment.EXPOSURE, 1.0)
        assertEquals(listOf(brush), edits.withoutGeometryChanges().retouch)
        assertEquals(0, edits.withoutGeometryChanges().rotation)
        assertEquals(listOf(brush), edits.withLookOf(PhotoEdits(filter = PhotoFilter.MONO)).retouch)
    }
}
