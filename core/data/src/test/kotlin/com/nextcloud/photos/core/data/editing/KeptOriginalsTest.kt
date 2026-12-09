/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.editing

import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.FileVersion
import com.nextcloud.photos.core.testing.FakeFileVersionService
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The original kept as a named version before an edit replaces the file (iOS `FileVersions.keepOriginal`). */
class KeptOriginalsTest {
    private val versions = FakeFileVersionService()
    private val kept = KeptOriginals(versions)
    private val client = ClientCredentials.Basic("https://cloud.example.com", "me", "me", "pw")

    @Test
    fun theCurrentVersionIsNamed() = runTest {
        versions.versions[FILE] = mutableListOf(FileVersion("200", null), FileVersion("100", null))
        assertTrue(kept.keep(client, FILE))
        assertEquals("Original (Nextcloud Photos)", versions.versions[FILE]!![0].label)
        assertEquals(null, versions.versions[FILE]!![1].label)
        assertEquals("200", kept.find(client, FILE)!!.id)
    }

    @Test
    fun theUsersNameStaysInside() = runTest {
        versions.versions[FILE] = mutableListOf(FileVersion("200", "Holiday"))
        assertTrue(kept.keep(client, FILE))
        assertEquals("Original (Nextcloud Photos): Holiday", versions.versions[FILE]!![0].label)
    }

    /** Edited into the file before: the first original is the one to keep, nothing is renamed. */
    @Test
    fun anOriginalKeptBeforeStays() = runTest {
        versions.versions[FILE] =
            mutableListOf(FileVersion("300", null), FileVersion("100", "Original (Nextcloud Photos)"))
        assertTrue(kept.keep(client, FILE))
        assertEquals(null, versions.versions[FILE]!![0].label)
        assertTrue(kept.restore(client, FILE))
        assertEquals(listOf(FILE to "100"), versions.restored)
    }

    @Test
    fun withoutVersionsNothingIsKept() = runTest {
        versions.available = false
        assertFalse(kept.keep(client, FILE))
        versions.available = true
        versions.versions[FILE] = mutableListOf()
        assertFalse(kept.keep(client, FILE))
        // A server that accepts the name but does not keep it: read back, so nothing may be replaced.
        versions.versions[FILE] = mutableListOf(FileVersion("200", null))
        versions.keepsLabels = false
        assertFalse(kept.keep(client, FILE))
        assertFalse(kept.restore(client, FILE))
    }

    private companion object {
        const val FILE = 4711L
    }
}
