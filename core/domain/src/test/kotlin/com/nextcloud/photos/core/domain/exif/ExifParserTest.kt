/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.exif

import com.nextcloud.photos.core.model.PhotoExif
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ExifParserTest {
    @Test
    fun cameraNames() {
        assertEquals("Nikon D700", ExifParser.cameraName("NIKON CORPORATION", "NIKON D700"))
        assertEquals("iPhone 14 Pro", ExifParser.cameraName("Apple", "iPhone 14 Pro"))
        assertEquals("Sony ILCE-7RM3", ExifParser.cameraName("SONY", "ILCE-7RM3"))
        assertEquals("Canon EOS 5D Mark III", ExifParser.cameraName("Canon", "Canon EOS 5D Mark III"))
        assertEquals("Olympus E-M5", ExifParser.cameraName("OLYMPUS IMAGING CORP.", "E-M5"))
        assertEquals("Pixel 8", ExifParser.cameraName(null, "Pixel 8"))
        assertEquals("Fujifilm", ExifParser.cameraName("FUJIFILM", ""))
        assertNull(ExifParser.cameraName(null, null))
    }

    @Test
    fun numbers() {
        assertEquals(5.6, ExifParser.number("28/5")!!, DELTA)
        assertEquals(8000.0, ExifParser.number(" 8000 ")!!, DELTA)
        assertNull(ExifParser.number("0/0"))
        assertNull(ExifParser.number("abc"))
    }

    @Test
    fun parsesTheServersTags() {
        // As stock Nextcloud returns them for the skeleton's Frog.jpg (exif and ifd0 merged).
        val exif = ExifParser.parse(
            mapOf(
                "Make" to "Canon",
                "Model" to "Canon EOS 5D Mark III",
                "ExposureTime" to "1/500",
                "FNumber" to "28/5",
                "ISOSpeedRatings" to "8000",
                "FocalLength" to "280/1",
                "Flash" to "16",
                "DateTimeOriginal" to "2012:06:30 16:15:15",
            ),
        )
        assertEquals(
            PhotoExif(
                camera = "Canon EOS 5D Mark III",
                focalLength = 280.0,
                fNumber = 5.6,
                exposureTime = 0.002,
                iso = 8000,
                flashFired = false,
                // The wall-clock time, as the server's original_date_time on Nextcloud 33
                localTime = 1_341_072_915,
            ),
            exif,
        )
        assertEquals("280 mm · ƒ/5.6 · 1/500 s · ISO 8000", ExifFormat.exposure(exif, Locale.US))
    }

    @Test
    fun apexValuesWhenPlainOnesAreMissing() {
        val exif = ExifParser.parse(mapOf("ApertureValue" to "4/1", "ShutterSpeedValue" to "8/1"))
        assertEquals(4.0, exif.fNumber!!, DELTA)
        assertEquals(1 / 256.0, exif.exposureTime!!, DELTA)
    }

    @Test
    fun placeholdersAndAbsurdValuesAreDropped() {
        val exif = ExifParser.parse(
            mapOf(
                "LensModel" to "----",
                "FocalLength" to "0/1",
                "FNumber" to "0/0",
                "ExposureTime" to "-1",
                "ISOSpeedRatings" to "0",
                "OffsetTimeOriginal" to "+25:00",
            ),
        )
        assertTrue(exif.isEmpty)
        assertNull(ExifParser.lensName("Unknown"))
        assertEquals("EF70-200mm f/2.8L IS II USM", ExifParser.lensName(" EF70-200mm f/2.8L IS II USM\u0000"))
    }

    @Test
    fun lensFromUndefinedTagAndPhoneDetails() {
        val exif = ExifParser.parse(
            mapOf(
                "Make" to "Apple",
                "Model" to "iPhone 15 Pro",
                "UndefinedTag_0xA434" to "iPhone 15 Pro back camera",
                "FocalLength" to "6763/1000",
                "FocalLengthIn35mmFilm" to "24",
                "OffsetTimeOriginal" to "-0530",
                "Flash" to "25",
                "ExposureTime" to "2/1",
            ),
        )
        assertEquals("iPhone 15 Pro back camera", exif.lens)
        assertEquals("-05:30", exif.offset)
        assertEquals(true, exif.flashFired)
        assertEquals("7 mm (24 mm) · 2.0 s", ExifFormat.exposure(exif, Locale.US))
    }

    @Test
    fun offsets() {
        assertEquals(9 * 3600, ExifParser.parseOffset("+09:00"))
        assertEquals(-(5 * 3600 + 30 * 60), ExifParser.parseOffset("-0530"))
        assertNull(ExifParser.parseOffset("+10:75"))
        assertNull(ExifParser.parseOffset("garbage"))
    }

    private companion object {
        const val DELTA = 1e-9
    }
}
