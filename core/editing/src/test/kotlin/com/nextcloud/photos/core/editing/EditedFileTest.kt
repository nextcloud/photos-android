/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.editing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.domain.editing.CropRect
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.domain.editing.PhotoFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** The edit rendered into a JPEG with the original's EXIF (docs/EDIT-FORMAT.md §6, iOS `PhotoEditor.write`). */
@RunWith(AndroidJUnit4::class)
class EditedFileTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** A 60 × 40 JPEG, red left, blue right, stored turned (EXIF orientation 6: shown 90° clockwise). */
    private fun original() = folder.newFile("IMG_1.JPG").also { file ->
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        for (x in 0 until WIDTH) {
            for (y in 0 until HEIGHT) bitmap.setPixel(x, y, if (x < WIDTH / 2) Color.RED else Color.BLUE)
        }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2024:07:14 18:30:00")
            setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, "+02:00")
            setAttribute(ExifInterface.TAG_MAKE, "Nextcloud")
            setLatLong(38.7174, -9.1331)
            saveAttributes()
        }
    }

    @Test
    fun theEditIsRenderedUprightAndTheExifStays() {
        val target = folder.newFile("out.jpg")
        // Shown upright the picture is 40 × 60, red on top; crop the top half and make it black and white.
        EditedFile.write(original(), PhotoEdits(crop = CropRect(0.0, 0.0, 1.0, 0.5), filter = PhotoFilter.MONO), target)
        val decoded = BitmapFactory.decodeFile(target.path)
        assertEquals(HEIGHT, decoded.width)
        assertEquals(WIDTH / 2, decoded.height)
        val pixel = decoded.getPixel(decoded.width / 2, decoded.height / 2)
        // Red in grey: no colour left.
        assertTrue(Math.abs(Color.red(pixel) - Color.blue(pixel)) < TOLERANCE)
        val exif = ExifInterface(target)
        assertEquals(ExifInterface.ORIENTATION_NORMAL, exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        assertEquals("2024:07:14 18:30:00", exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals("+02:00", exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL))
        assertEquals("Nextcloud", exif.getAttribute(ExifInterface.TAG_MAKE))
        val position = exif.latLong!!
        assertEquals(38.7174, position[0], 1e-4)
        assertEquals(-9.1331, position[1], 1e-4)
        assertEquals(HEIGHT, exif.getAttributeInt(ExifInterface.TAG_PIXEL_X_DIMENSION, 0))
        assertEquals(WIDTH / 2, exif.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, 0))
    }

    @Test
    fun theOriginalIsLoadedWithItsOrientation() {
        val upright = EditedFile.load(original())!!
        assertEquals(HEIGHT, upright.width)
        assertEquals(WIDTH, upright.height)
        val top = upright.getPixel(upright.width / 2, 2)
        assertTrue(Color.red(top) > Color.blue(top))
    }

    private companion object {
        const val WIDTH = 60
        const val HEIGHT = 40
        const val QUALITY = 95
        const val TOLERANCE = 12
    }
}
