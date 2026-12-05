/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.demo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * The "server" of the benchmarks' synthetic library (SPEC §13): answers every preview request of the demo account with
 * a JPEG drawn on the device, so Coil runs as with a server (fetch, disk and memory cache, decode) without network.
 * A few dozen distinct images per size are drawn once and kept; the photo's id picks one.
 */
internal object DemoPreviews {
    private const val SHADES = 48
    private const val FULL_CIRCLE = 360f
    private const val SATURATION = 0.55f
    private const val VALUE = 0.85f
    private const val DARKER = 0.6f
    private const val CIRCLE_RADIUS = 0.22f
    private const val CIRCLE_ALPHA = 140
    private const val JPEG_QUALITY = 85
    private const val DEFAULT_SIZE = 256
    private const val MIN_SIZE = 16

    /** Larger previews (the viewer's 4096) are served at this size: enough for the emulator's screen. */
    private const val MAX_SIZE = 1024
    private val JPEG = "image/jpeg".toMediaType()
    private val images = ConcurrentHashMap<Int, ByteArray>()

    val client: OkHttpClient by lazy { OkHttpClient.Builder().addInterceptor(::serve).build() }

    private fun serve(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        val size = (url.queryParameter("x")?.toIntOrNull() ?: DEFAULT_SIZE).coerceIn(MIN_SIZE, MAX_SIZE)
        // …/core/preview?fileId=1 or …/apps/photos/api/v1/preview/1
        val fileId = url.queryParameter("fileId")?.toLongOrNull() ?: url.pathSegments.lastOrNull()?.toLongOrNull() ?: 0
        val shade = (fileId % SHADES).toInt()
        val bytes = images.getOrPut(size * SHADES + shade) { draw(size, shade) }
        return Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(HTTP_OK)
            .message("OK")
            .body(bytes.toResponseBody(JPEG))
            .build()
    }

    private fun draw(size: Int, shade: Int): ByteArray {
        val hue = shade * FULL_CIRCLE / SHADES
        val light = Color.HSVToColor(floatArrayOf(hue, SATURATION, VALUE))
        val dark = Color.HSVToColor(floatArrayOf((hue + FULL_CIRCLE / 2) % FULL_CIRCLE, SATURATION, VALUE * DARKER))
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), light, dark, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        paint.shader = null
        paint.color = Color.WHITE
        paint.alpha = CIRCLE_ALPHA
        canvas.drawCircle(size / 2f, size / 2f, size * CIRCLE_RADIUS, paint)
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }

    private const val HTTP_OK = 200
}
