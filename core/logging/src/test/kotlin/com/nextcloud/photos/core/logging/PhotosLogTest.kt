/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PhotosLogTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun hostIsHashedAndStable() {
        val hash = PhotosLog.host("https://Cloud.Example.com:8443/nextcloud")
        assertEquals(hash, PhotosLog.host("https://cloud.example.com/other"))
        assertFalse(hash.contains("example"))
        assertTrue(hash.startsWith("host-"))
    }

    @Test
    fun ringBufferKeepsTwoFiles() {
        val dir = folder.root
        val line = "x".repeat(1024) + "\n"
        repeat((PhotosLog.MAX_FILE_BYTES / line.length * 3).toInt()) { PhotosLog.append(dir, line) }

        assertTrue(File(dir, PhotosLog.CURRENT).exists())
        assertTrue(File(dir, PhotosLog.PREVIOUS).exists())
        assertEquals(2, dir.listFiles()!!.size)
        assertTrue(File(dir, PhotosLog.PREVIOUS).length() <= PhotosLog.MAX_FILE_BYTES + line.length)
    }
}
