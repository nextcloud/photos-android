/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.organize

import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.MetadataEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class MetadataRewriterTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun jpeg(): File = File(folder.root, "a.jpg").apply { writeBytes(MetadataEditorTest.JPEG) }

    @Test
    fun writesDateOffsetAndPosition() {
        val file = jpeg()
        val local = 1_718_356_320L // 2024-06-14 09:12:00

        assertTrue(
            MetadataRewriter.rewrite(
                file,
                MetadataEdit(
                    1,
                    serverTime = 1,
                    localTime = local,
                    captureOffset = 7_200,
                    latitude = 48.8566,
                    longitude = 2.3522,
                ),
            ),
        )

        val (date, offset, position) = MetadataRewriter.read(file)
        assertEquals("2024:06:14 09:12:00", date)
        assertEquals("+02:00", offset)
        assertEquals(48.8566, position!![0], 1e-4)
        assertEquals(2.3522, position[1], 1e-4)
    }

    @Test
    fun removesThePosition() {
        val file = jpeg()
        MetadataRewriter.rewrite(file, MetadataEdit(1, latitude = 1.0, longitude = 2.0))

        assertTrue(MetadataRewriter.rewrite(file, MetadataEdit(1, removeLocation = true)))

        assertNull(MetadataRewriter.read(file).third)
    }

    @Test
    fun formats() {
        assertEquals("-05:30", MetadataRewriter.exifOffset(-19_800))
        assertFalse(MetadataRewriter.canRewrite("IMG_1.HEIC"))
        assertTrue(MetadataRewriter.canRewrite("IMG_1.JPG"))
    }

    @Test
    fun aBrokenJpegIsNotChanged() {
        val file = File(folder.root, "b.jpg").apply { writeBytes(Base64.decode(BROKEN, Base64.DEFAULT)) }

        assertFalse(MetadataRewriter.rewrite(file, MetadataEdit(1, latitude = 1.0, longitude = 2.0)))
    }

    private companion object {
        /** A JPEG whose second quantisation table is cut short: viewers show it, ExifInterface can't rewrite it. */
        const val BROKEN =
            "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA0JCgsKCA0LCgsODg0PEyAVExISEyccHhcgLikxMC4pLSwzOko+MzZGNy" +
                "wtQFdBRkxOUlNSMj5aYVpQYEpRUk//2wBDAQ4ODhMREyYVFSZPNS01T09PT09PT09PT09PT09PT09PT09PT09PT09P" +
                "T09PT09PT09PT09PT09PT09PT0//wAARCAAQABADASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAAAAT/xAAUEA" +
                "EAAAAAAAAAAAAAAAAAAAAA/8QAFQEBAQAAAAAAAAAAAAAAAAAABQb/xAAUEQEAAAAAAAAAAAAAAAAAAAAA/9oADAMB" +
                "AAIRAxEAPwCUAQpH/9k="
    }
}
