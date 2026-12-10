/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.wear

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import com.nextcloud.photos.core.model.WatchDigest
import java.time.LocalDate
import java.time.ZoneOffset

/** A day and a digest of it, with photos drawn as gradients. */
object TestPhotos {
    val today: LocalDate = LocalDate.of(2026, 12, 10)

    private val colors = listOf(
        0xFF1E88E5.toInt() to 0xFFFFC107.toInt(),
        0xFF43A047.toInt() to 0xFF00ACC1.toInt(),
        0xFFE53935.toInt() to 0xFF8E24AA.toInt(),
        0xFFFB8C00.toInt() to 0xFF3949AB.toInt(),
    )

    fun photo(id: Long, section: WatchDigest.Section, year: Int, place: String? = null, favorite: Boolean = false) =
        WatchDigest.Photo(
            id = id,
            section = section,
            captureTime = LocalDate.of(year, 12, 10).atTime(12, 0).toEpochSecond(ZoneOffset.UTC),
            offset = 0,
            place = place,
            favorite = favorite,
            file = WatchDigest.fileName(id, "e$id"),
        )

    val digest = WatchDigest(
        day = today.toEpochDay(),
        onThisDayTitle = "On this day",
        photos = listOf(
            photo(1, WatchDigest.Section.ON_THIS_DAY, 2023, "Lisbon", favorite = true),
            photo(2, WatchDigest.Section.ON_THIS_DAY, 2021, "Porto"),
            photo(3, WatchDigest.Section.ON_THIS_DAY, 2019),
            photo(4, WatchDigest.Section.FAVORITES, 2025, "Berlin", favorite = true),
            photo(5, WatchDigest.Section.FAVORITES, 2024, favorite = true),
        ),
        photoOfTheDay = 1,
    )

    /** A photo of [size] pixels: a diagonal gradient, different per file. */
    fun bitmap(file: String, size: Int): Bitmap {
        val (start, end) = colors[(file.substringBefore('-').toInt() - 1).mod(colors.size)]
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
            val paint = Paint().apply {
                shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), start, end, Shader.TileMode.CLAMP)
            }
            Canvas(bitmap).drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        }
    }
}
