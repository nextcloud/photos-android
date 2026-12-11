/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.faces

import com.nextcloud.photos.core.domain.faces.DevicePeopleDocument.FaceRef
import com.nextcloud.photos.core.model.FaceBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The names and assignments shared between the user's devices (the iOS `DevicePeopleDocumentTests` cases). */
class DevicePeopleDocumentTest {
    private val face = FaceBox(0.2, 0.3, 0.1, 0.12)
    private val sameFace = FaceBox(0.201, 0.302, 0.099, 0.119)

    @Test
    fun theNewerNameWinsAndNoFaceIsLost() {
        val (named, id) = DevicePeopleDocument().name(null, "Anna", listOf(FaceRef.of(1, face, 10.0)), 10.0)
        // Renamed on the Mac later, a face added on the phone meanwhile.
        val mac = named.name(id, "Anna Schmidt", emptyList(), 20.0).first
        val phone = named.assign(listOf(FaceRef.of(2, face, 15.0)), id, 15.0)
        val merged = phone.merged(mac)
        assertEquals("Anna Schmidt", merged.people[id]?.name)
        assertEquals(2, merged.people[id]?.faces?.size)
        // The same both ways round.
        assertEquals("Anna Schmidt", mac.merged(phone).people[id]?.name)
        assertEquals(2, mac.merged(phone).people[id]?.faces?.size)
    }

    @Test
    fun aFaceSaidBothWaysKeepsTheNewerWord() {
        var (document, id) = DevicePeopleDocument().name(null, "Ben", listOf(FaceRef.of(1, face, 1.0)), 1.0)
        assertEquals(true, document.people[id]?.says(1, sameFace))
        document = document.reject(listOf(FaceRef.of(1, sameFace, 5.0)), id, 5.0)
        assertEquals(false, document.people[id]?.says(1, face))
        document = document.assign(listOf(FaceRef.of(1, face, 9.0)), id, 9.0)
        assertEquals(true, document.people[id]?.says(1, face))
        assertNull(document.people[id]?.says(2, face))
        // A face assigned to someone else leaves the first person.
        val (withCarla, other) = document.name(null, "Carla", emptyList(), 10.0)
        document = withCarla.assign(listOf(FaceRef.of(1, face, 11.0)), other, 11.0)
        assertNull(document.people[id]?.says(1, face))
        assertEquals(true, document.people[other]?.says(1, face))
    }

    @Test
    fun mergesAndDeletionsResolve() {
        var document = DevicePeopleDocument()
        val a = document.name(null, "Anna", listOf(FaceRef.of(1, face, 1.0)), 1.0).also { document = it.first }.second
        val b = document.name(null, "Anna S.", listOf(FaceRef.of(2, face, 1.0)), 1.0).also {
            document = it.first
        }.second
        val c = document.name(null, "Carl", emptyList(), 1.0).also { document = it.first }.second
        document = document.merge(b, a, 2.0)
        assertEquals(a, document.resolved(b))
        assertEquals(2, document.people[a]?.faces?.size)
        assertEquals(listOf(a, c).sorted(), document.activePeople.keys.sorted())
        document = document.delete(c, 3.0)
        assertNull(document.resolved(c))
        assertEquals(1, document.activePeople.size)
    }

    @Test
    fun readsWhatAnotherVersionWroteAndKeepsItsFields() {
        // A newer app may write more; an older document may leave fields out.
        val json = """
            {"version": 2, "people": {"p1": {"name": "Anna", "faces": [{"fileId": 5, "box": {"x": 0.1, "y": 0.1,
            "width": 0.2, "height": 0.2}, "at": 3}], "colour": "red"}}, "devices": ["mac"]}
        """.trimIndent()
        val document = DevicePeopleDocument.decode(json)!!
        assertEquals(2, document.version)
        assertEquals("Anna", document.people["p1"]?.name)
        assertEquals(0.0, document.people["p1"]?.updatedAt)
        assertTrue(document.people["p1"]?.rejected?.isEmpty() == true)
        val written = document.encode()
        assertTrue(written.contains("\"colour\":\"red\""))
        assertTrue(written.contains("\"devices\":[\"mac\"]"))
        assertEquals(document, DevicePeopleDocument.decode(written))
        assertNull(DevicePeopleDocument.decode("not json"))
    }

    @Test
    fun boxesAreRoundedAsIosWritesThem() {
        val ref = FaceRef.of(1, FaceBox(0.12345, 0.6789, 0.1, 0.2), 1.0)
        assertEquals(0.123, ref.box.x, 0.0)
        assertEquals(0.679, ref.box.y, 0.0)
    }
}
