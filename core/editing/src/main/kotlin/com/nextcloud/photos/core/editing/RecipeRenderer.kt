/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.editing

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.HardwareRenderer
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.graphics.Shader
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.os.Build
import androidx.annotation.RequiresApi
import com.nextcloud.photos.core.domain.editing.ColorAdjust
import com.nextcloud.photos.core.domain.editing.EditGeometry
import com.nextcloud.photos.core.domain.editing.GeometryPlan
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.logging.PhotosLog
import kotlin.math.roundToInt

/**
 * Renders the edit of a photo on a picture of it (SPEC §7.16, docs/EDIT-FORMAT.md §4): the colour and tone
 * adjustments, then the geometry. The picture can be any size (a grid preview, the viewer's, the original): the
 * recipe fits all of them.
 *
 * Colours are rendered with the AGSL shader of [AgslColor] on Android 13 and later, and with the same arithmetic on
 * the CPU ([ColorAdjust.apply]) before; both are compared with the reference in the golden tests.
 */
object RecipeRenderer {
    private const val CHANNEL = 255.0
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8
    private const val ALPHA_SHIFT = 24
    private const val BYTE = 0xFF
    private const val TAG = "RecipeRenderer"

    /** Pictures of up to this many pixels (grid tiles) are quicker on the CPU than with a GPU round trip. */
    private const val CPU_PIXELS = 256 * 256

    /** The shader can be used: Android 13 or later. */
    val gpuAvailable: Boolean get() = Build.VERSION.SDK_INT >= AgslColor.MIN_API

    /** [source] with [edits]: a new bitmap, or [source] itself when the edit changes nothing this app renders. */
    fun render(source: Bitmap, edits: PhotoEdits, useShader: Boolean = gpuAvailable): Bitmap {
        val colored = renderColor(source, ColorAdjust.of(edits), useShader)
        val result = renderGeometry(colored, edits)
        if (colored !== source && colored !== result) colored.recycle()
        return result
    }

    /** Only the colours and tones; the size stays. */
    fun renderColor(source: Bitmap, adjust: ColorAdjust, useShader: Boolean = gpuAvailable): Bitmap {
        if (adjust.isIdentity) return source
        val input = software(source)
        if (useShader && Build.VERSION.SDK_INT >= AgslColor.MIN_API && input.width * input.height > CPU_PIXELS) {
            try {
                return shaderColor(input, adjust)
            } catch (@Suppress("TooGenericExceptionCaught") e: RuntimeException) {
                // A device whose shader compiler fails: the CPU renders the same.
                PhotosLog.w(TAG, "Shader failed, rendering on the CPU", e)
            }
        }
        return cpuColor(input, adjust)
    }

    /**
     * The colours with the AGSL shader, drawn into a new bitmap. Runtime shaders draw only on the GPU, so the picture
     * is rendered by a [HardwareRenderer] into an [ImageReader]'s buffer and copied out.
     */
    @RequiresApi(AgslColor.MIN_API)
    fun shaderColor(source: Bitmap, adjust: ColorAdjust): Bitmap {
        val width = source.width
        val height = source.height
        val picture = BitmapShader(software(source), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val paint = Paint().apply { shader = AgslColor.withInput(AgslColor.shader(adjust), picture) }
        val reader = ImageReader.newInstance(
            width,
            height,
            PixelFormat.RGBA_8888,
            1,
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or
                HardwareBuffer.USAGE_CPU_READ_OFTEN,
        )
        val node = RenderNode("edit").apply { setPosition(0, 0, width, height) }
        val renderer = HardwareRenderer()
        try {
            val canvas = node.beginRecording()
            canvas.drawPaint(paint)
            node.endRecording()
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            return reader.acquireNextImage().use(::copy)
        } finally {
            renderer.destroy()
            node.discardDisplayList()
            reader.close()
        }
    }

    /** A software bitmap of a rendered [image]: from its hardware buffer, or read from its pixels. */
    @RequiresApi(AgslColor.MIN_API)
    private fun copy(image: Image): Bitmap {
        image.hardwareBuffer?.use { buffer ->
            Bitmap.wrapHardwareBuffer(buffer, ColorSpace.get(ColorSpace.Named.SRGB))?.let { rendered ->
                return rendered.copy(Bitmap.Config.ARGB_8888, false).also { rendered.recycle() }
            }
        }
        val plane = image.planes.first()
        val stride = plane.rowStride / plane.pixelStride
        val padded = Bitmap.createBitmap(stride, image.height, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(plane.buffer)
        if (stride == image.width) return padded
        return Bitmap.createBitmap(padded, 0, 0, image.width, image.height).also { padded.recycle() }
    }

    /** The colours with [ColorAdjust.apply] for each pixel (Android 12 and older). */
    fun cpuColor(source: Bitmap, adjust: ColorAdjust): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        software(source).getPixels(pixels, 0, width, 0, 0, width, height)
        for (index in pixels.indices) {
            val pixel = pixels[index]
            val (r, g, b) = adjust.apply(
                (pixel shr RED_SHIFT and BYTE) / CHANNEL,
                (pixel shr GREEN_SHIFT and BYTE) / CHANNEL,
                (pixel and BYTE) / CHANNEL,
            )
            pixels[index] = (pixel ushr ALPHA_SHIFT shl ALPHA_SHIFT) or
                ((r * CHANNEL).roundToInt() shl RED_SHIFT) or
                ((g * CHANNEL).roundToInt() shl GREEN_SHIFT) or
                (b * CHANNEL).roundToInt()
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    /**
     * Straighten, quarter turns, mirror and crop (EDIT-FORMAT §4.8); without [crop] everything but the crop (what the
     * crop tool shows under its frame). [source] itself when nothing moves.
     */
    fun renderGeometry(source: Bitmap, edits: PhotoEdits, crop: Boolean = true): Bitmap {
        val plan = EditGeometry.plan(source.width, source.height, edits, crop)
        if (plan.isIdentity(source)) return source
        val output = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        // Rounding the straightened size can leave a part of a pixel uncovered at the edges.
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(software(source), plan.matrix(), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return output
    }

    /** The transform of [plan] as an Android matrix. */
    fun GeometryPlan.matrix(): Matrix = Matrix().apply {
        val t = transform
        setValues(
            floatArrayOf(
                t.a.toFloat(), t.b.toFloat(), t.c.toFloat(),
                t.d.toFloat(), t.e.toFloat(), t.f.toFloat(),
                0f, 0f, 1f,
            ),
        )
    }

    private fun GeometryPlan.isIdentity(source: Bitmap) = width == source.width && height == source.height &&
        transform.a == 1.0 && transform.b == 0.0 && transform.c == 0.0 &&
        transform.d == 0.0 && transform.e == 1.0 && transform.f == 0.0

    /** Pixels the CPU can read and draw: hardware bitmaps (Coil's default) are copied. */
    private fun software(bitmap: Bitmap): Bitmap =
        if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
}
