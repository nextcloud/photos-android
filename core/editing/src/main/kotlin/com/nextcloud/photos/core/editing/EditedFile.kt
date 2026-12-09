/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.editing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import java.io.File
import java.io.IOException

/**
 * The edit rendered into a file (SPEC §7.16, as iOS `PhotoEditor.write`, docs/EDIT-FORMAT.md §6): the original at full
 * resolution with its orientation applied, the recipe on it, written as JPEG (quality 0.92 as iOS) with the original's
 * EXIF — dates, GPS, camera — kept, the orientation reset to normal and the pixel size updated.
 */
object EditedFile {
    const val JPEG_QUALITY = 92

    /** The EXIF tags the rendered file does not take over: the picture's own size and orientation. */
    private val OWN_TAGS = setOf(
        ExifInterface.TAG_ORIENTATION,
        ExifInterface.TAG_IMAGE_WIDTH,
        ExifInterface.TAG_IMAGE_LENGTH,
        ExifInterface.TAG_PIXEL_X_DIMENSION,
        ExifInterface.TAG_PIXEL_Y_DIMENSION,
        ExifInterface.TAG_THUMBNAIL_IMAGE_LENGTH,
        ExifInterface.TAG_THUMBNAIL_IMAGE_WIDTH,
        ExifInterface.TAG_JPEG_INTERCHANGE_FORMAT,
        ExifInterface.TAG_JPEG_INTERCHANGE_FORMAT_LENGTH,
        ExifInterface.TAG_STRIP_OFFSETS,
        ExifInterface.TAG_STRIP_BYTE_COUNTS,
        ExifInterface.TAG_ROWS_PER_STRIP,
        ExifInterface.TAG_COMPRESSION,
        ExifInterface.TAG_BITS_PER_SAMPLE,
        ExifInterface.TAG_SAMPLES_PER_PIXEL,
        ExifInterface.TAG_PHOTOMETRIC_INTERPRETATION,
        ExifInterface.TAG_PLANAR_CONFIGURATION,
        ExifInterface.TAG_Y_CB_CR_SUB_SAMPLING,
        ExifInterface.TAG_Y_CB_CR_POSITIONING,
        ExifInterface.TAG_NEW_SUBFILE_TYPE,
        ExifInterface.TAG_SUBFILE_TYPE,
    )

    /** Every EXIF tag ExifInterface knows, by its public constant names. */
    private val ALL_TAGS: List<String> by lazy {
        ExifInterface::class.java.fields
            .filter { it.name.startsWith("TAG_") && it.type == String::class.java }
            .mapNotNull { it.get(null) as? String }
            .distinct()
    }

    /** Renders [edits] on [original] and writes the result as a JPEG to [target]. Throws when it cannot be read. */
    fun write(original: File, edits: PhotoEdits, target: File) {
        val upright = load(original) ?: throw IOException("Can't decode the original")
        val rendered = RecipeRenderer.render(upright, edits)
        try {
            target.outputStream().use { out ->
                if (!rendered.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                    throw IOException("Can't write the edited picture")
                }
            }
            copyExif(original, target, rendered.width, rendered.height)
        } finally {
            if (rendered !== upright) rendered.recycle()
            upright.recycle()
        }
    }

    /** The picture of [file] with its EXIF orientation applied (what the recipe's coordinates refer to). */
    fun load(file: File): Bitmap? {
        val decoded = BitmapFactory.decodeFile(
            file.path,
            BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        ) ?: return null
        val exif = runCatching { ExifInterface(file) }.getOrNull() ?: return decoded
        val matrix = orientationMatrix(exif.rotationDegrees, exif.isFlipped)
        if (matrix.isIdentity) return decoded
        return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
            if (it !== decoded) decoded.recycle()
        }
    }

    /** Turned, then mirrored (as Glide's `TransformationUtils`: transpose = 90° and a mirror). */
    private fun orientationMatrix(degrees: Int, flipped: Boolean) = Matrix().apply {
        if (degrees != 0) postRotate(degrees.toFloat())
        if (flipped) postScale(-1f, 1f)
    }

    /** The original's EXIF in [target], with the orientation reset and the new size. */
    fun copyExif(original: File, target: File, width: Int, height: Int) {
        val source = runCatching { ExifInterface(original) }.getOrNull() ?: return
        val exif = ExifInterface(target)
        ALL_TAGS.filter { it !in OWN_TAGS }.forEach { tag ->
            source.getAttribute(tag)?.let { exif.setAttribute(tag, it) }
        }
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        exif.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, width.toString())
        exif.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, height.toString())
        exif.saveAttributes()
    }
}
