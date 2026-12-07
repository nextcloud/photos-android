/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.DeviceMediaKey
import com.nextcloud.photos.core.model.MediaStoreCursor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanCursorTest {
    private val stored = StoredCursor(version = "v1", generation = 40, scope = "s", fullScanAt = NOW - 1000)

    private fun mode(
        stored: StoredCursor? = this.stored,
        current: MediaStoreCursor = MediaStoreCursor("v1", 50),
        scope: String = "s",
        partial: Boolean = false,
        now: Long = NOW,
        force: Boolean = false,
    ) = ScanCursor.mode(stored, current, scope, partial, now, force)

    @Test
    fun aMovedGenerationReadsOnlyWhatChanged() {
        assertEquals(ScanMode.INCREMENTAL, mode())
        assertEquals(ScanMode.UNCHANGED, mode(current = MediaStoreCursor("v1", 40)))
    }

    @Test
    fun everythingIsComparedWithoutAUsableCursor() {
        assertEquals("first pass", ScanMode.FULL, mode(stored = null))
        assertEquals("rebuilt media database", ScanMode.FULL, mode(current = MediaStoreCursor("v2", 50)))
        assertEquals("other choices", ScanMode.FULL, mode(scope = "other"))
        assertEquals("picked photos do not move generations", ScanMode.FULL, mode(partial = true))
        assertEquals("Android 10 and older", ScanMode.FULL, mode(current = MediaStoreCursor("v1", null)))
        assertEquals("generation went back", ScanMode.FULL, mode(current = MediaStoreCursor("v1", 10)))
        assertEquals("asked for", ScanMode.FULL, mode(force = true))
    }

    @Test
    fun onceADayEverythingIsCompared() {
        assertEquals(ScanMode.INCREMENTAL, mode(now = stored.fullScanAt + ScanCursor.FULL_SCAN_INTERVAL_MS - 1))
        assertEquals(ScanMode.FULL, mode(now = stored.fullScanAt + ScanCursor.FULL_SCAN_INTERVAL_MS))
        assertEquals("clock went back", ScanMode.FULL, mode(now = stored.fullScanAt - 1))
    }

    @Test
    fun aFileIsReadWhenNewMovedChangedOrPastTheCursor() {
        val known = DeviceMediaKey(1, "DCIM/Camera/", "a.jpg", 10, 100, generationModified = 30)
        assertTrue("new", ScanCursor.needsRead(ScanMode.UNCHANGED, 40, known, null))
        assertFalse("same", ScanCursor.needsRead(ScanMode.FULL, 40, known, known))
        assertTrue("renamed", ScanCursor.needsRead(ScanMode.FULL, 40, known.copy(displayName = "b.jpg"), known))
        assertTrue("moved", ScanCursor.needsRead(ScanMode.FULL, 40, known.copy(relativePath = "DCIM/X/"), known))
        assertTrue("other size", ScanCursor.needsRead(ScanMode.UNCHANGED, 40, known.copy(size = 11), known))
        assertTrue("modified", ScanCursor.needsRead(ScanMode.FULL, 40, known.copy(dateModified = 101), known))
        // Another column (date taken, favourite) changed: only the generation tells.
        val touched = known.copy(generationModified = 45)
        assertTrue(ScanCursor.needsRead(ScanMode.INCREMENTAL, 40, touched, known))
        assertFalse("before the cursor", ScanCursor.needsRead(ScanMode.INCREMENTAL, 45, touched, known))
        assertFalse(ScanCursor.needsRead(ScanMode.FULL, 40, touched, known))
    }

    @Test
    fun contentChangesAreSizeOrModificationTime() {
        assertFalse(ScanCursor.contentChanged(10, 100, 10, 100))
        assertTrue(ScanCursor.contentChanged(11, 100, 10, 100))
        assertTrue(ScanCursor.contentChanged(10, 101, 10, 100))
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
