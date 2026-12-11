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
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.os.Build
import androidx.annotation.RequiresApi
import com.nextcloud.photos.core.domain.editing.Adjustment
import com.nextcloud.photos.core.domain.editing.AutoEnhance
import com.nextcloud.photos.core.domain.editing.ColorLook
import com.nextcloud.photos.core.domain.editing.EditGeometry
import com.nextcloud.photos.core.domain.editing.GeometryPlan
import com.nextcloud.photos.core.domain.editing.Inpainting
import com.nextcloud.photos.core.domain.editing.MaskAdjustment
import com.nextcloud.photos.core.domain.editing.MaskBlend
import com.nextcloud.photos.core.domain.editing.MaskField
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.domain.editing.SpatialEffects
import com.nextcloud.photos.core.logging.PhotosLog
import kotlin.math.roundToInt

/**
 * Renders the edit of a photo on a picture of it (SPEC §7.16, docs/EDIT-FORMAT.md §4.1): removed objects, noise
 * reduction, the colours (adjustments, curves, colour mixer), the masks, the filter, sharpness and vignette, then the
 * geometry. The picture can be any size (a grid preview, the viewer's, the original): the recipe fits all of them.
 *
 * Each step is an AGSL shader on Android 13 and later ([AgslColor], [AgslMask], [AgslSpatial]), and the same
 * arithmetic on the CPU before ([ColorLook.apply], [MaskBlend], [SpatialEffects]); the golden tests compare both.
 */
@Suppress("TooManyFunctions") // each step on the GPU and on the CPU
object RecipeRenderer {
    private const val CHANNEL = 255.0
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8
    private const val ALPHA_SHIFT = 24
    private const val BYTE = 0xFF
    private const val TAG = "RecipeRenderer"

    /** Pictures of up to this many pixels (grid tiles) are quicker on the CPU than with a GPU round trip. */
    private const val CPU_PIXELS = 256 * 256

    /** The shaders can be used: Android 13 or later. */
    val gpuAvailable: Boolean get() = Build.VERSION.SDK_INT >= AGSL_MIN_API

    /** [source] with [edits]: a new bitmap, or [source] itself when the edit changes nothing this app renders. */
    fun render(source: Bitmap, edits: PhotoEdits, useShader: Boolean = gpuAvailable): Bitmap {
        val looked = renderLook(source, edits, useShader)
        val result = renderGeometry(looked, edits)
        if (looked !== source && looked !== result) looked.recycle()
        return result
    }

    /**
     * Everything but the geometry (EDIT-FORMAT §4.1 steps 2–8): the picture keeps its size. [vignetteAt] is where the
     * vignette is centred, when [source] is not the whole picture (the editor's, turned and cropped). [masks] gives
     * what each mask covers (null: nothing); by default the masks are found on [source] with the objects removed.
     */
    fun renderLook(
        source: Bitmap,
        edits: PhotoEdits,
        useShader: Boolean = gpuAvailable,
        vignetteAt: SpatialEffects.Vignette? = null,
        masks: ((MaskAdjustment) -> MaskField?)? = null,
    ): Bitmap {
        var image = source
        fun step(next: Bitmap) {
            if (image !== source && image !== next) image.recycle()
            image = next
        }
        step(renderRetouch(image, edits))
        val retouched = image
        val maskOf = masks ?: { mask: MaskAdjustment -> EditMasks.field(mask, retouched) }
        step(renderDenoise(image, edits, useShader))
        step(renderAutoEnhance(image, edits))
        val look = ColorLook.of(edits)
        val masked = edits.normalized.masks
        if (masked.isEmpty()) {
            step(renderColor(image, look, useShader))
        } else {
            // The masks come between the colour mixer and the filter (EDIT-FORMAT §4.1 steps 6–8).
            step(renderColor(image, look.withoutFilter, useShader))
            masked.forEach { mask -> maskOf(mask)?.let { step(renderMask(image, mask, it, useShader)) } }
            step(renderColor(image, look.filterOnly, useShader))
        }
        step(
            renderDetail(
                image,
                edits,
                useShader,
                vignetteAt ?: SpatialEffects.Vignette.of(source.width, source.height),
            ),
        )
        return image
    }

    /**
     * The objects removed with the Erase tool filled in (EDIT-FORMAT §4.9, before colour, on the photo's own pixels;
     * [Inpainting], on the CPU); [source] when there are none.
     */
    fun renderRetouch(source: Bitmap, edits: PhotoEdits): Bitmap {
        if (edits.retouch.isEmpty()) return source
        val input = software(source)
        val pixels = pixelsOf(input)
        val filled = Inpainting.apply(pixels, input.width, input.height, edits.retouch)
        return if (filled === pixels) source else bitmapOf(filled, input)
    }

    /**
     * Auto-enhance (EDIT-FORMAT §4.1 step 3, after noise reduction): [AutoEnhance] worked out from [source] itself, on
     * the CPU (a table and a vibrance per pixel); [source] when it is off or changes nothing.
     */
    fun renderAutoEnhance(source: Bitmap, edits: PhotoEdits): Bitmap {
        if (!edits.autoEnhance) return source
        val input = software(source)
        val pixels = pixelsOf(input)
        val enhanced = AutoEnhance.analyze(pixels, input.width, input.height).apply(pixels)
        return if (enhanced === pixels) source else bitmapOf(enhanced, input)
    }

    /** Colour, then luminance noise reduction (EDIT-FORMAT §4.3); [source] when there is none. */
    fun renderDenoise(source: Bitmap, edits: PhotoEdits, useShader: Boolean = gpuAvailable): Bitmap {
        val luminance = edits[Adjustment.NOISE_REDUCTION]
        val radius = SpatialEffects.colorRadius(edits[Adjustment.COLOR_NOISE_REDUCTION], source.width, source.height)
        if (luminance <= 0 && radius < SpatialEffects.MIN_COLOR_RADIUS) return source
        val input = software(source)
        val pixels = pixelsOf(input)
        val field = SpatialEffects.blurField(pixels, input.width, input.height, radius)
        if (useShader && useGpu(input)) {
            gpu(input) { width, height -> AgslSpatial.denoise(width, height, luminance, field) }?.let { return it }
        }
        return bitmapOf(SpatialEffects.denoise(pixels, input.width, input.height, luminance, field), input)
    }

    /** The colours (EDIT-FORMAT §4.1 steps 4–8 without masks, sharpness and vignette); [source] when unchanged. */
    fun renderColor(source: Bitmap, look: ColorLook, useShader: Boolean = gpuAvailable): Bitmap {
        if (look.isIdentity) return source
        val input = software(source)
        if (useShader && useGpu(input)) {
            gpu(input) { _, _ -> AgslColor.shader(look) }?.let { return it }
        }
        return cpuColor(input, look)
    }

    /** [mask]'s adjustments where [field] covers [source] (EDIT-FORMAT §4.6); [source] when it changes nothing. */
    fun renderMask(source: Bitmap, mask: MaskAdjustment, field: MaskField, useShader: Boolean = gpuAvailable): Bitmap {
        if (mask.isIdentity) return source
        val input = software(source)
        if (useShader && useGpu(input)) {
            val bitmap = EditMasks.bitmap(field)
            gpu(input) { width, height -> AgslMask.shader(width, height, mask, bitmap, invert = false) }
                ?.let { return it }
        }
        return bitmapOf(MaskBlend.apply(pixelsOf(input), input.width, input.height, mask, field), input)
    }

    /** A mask with the AGSL shader (for the golden tests: whatever the picture's size). */
    @RequiresApi(AgslColor.MIN_API)
    fun shaderMask(source: Bitmap, mask: MaskAdjustment, field: MaskField): Bitmap = draw(
        software(source),
        AgslMask.shader(source.width.toFloat(), source.height.toFloat(), mask, EditMasks.bitmap(field), false),
    )

    /** Sharpness, then vignette (EDIT-FORMAT §4.1 step 8); [source] when there is neither. */
    fun renderDetail(
        source: Bitmap,
        edits: PhotoEdits,
        useShader: Boolean = gpuAvailable,
        vignetteAt: SpatialEffects.Vignette = SpatialEffects.Vignette.of(source.width, source.height),
    ): Bitmap {
        val sharpness = edits[Adjustment.SHARPNESS]
        val vignette = edits[Adjustment.VIGNETTE]
        if (sharpness <= 0 && vignette <= 0) return source
        val input = software(source)
        if (useShader && useGpu(input)) {
            gpu(input) { width, height -> AgslSpatial.detail(width, height, sharpness, vignette, vignetteAt) }
                ?.let { return it }
        }
        val pixels = SpatialEffects.detail(
            pixelsOf(input),
            input.width,
            input.height,
            sharpness,
            vignette,
            vignetteAt,
        )
        return bitmapOf(pixels, input)
    }

    private fun useGpu(input: Bitmap) = Build.VERSION.SDK_INT >= AGSL_MIN_API && input.width * input.height > CPU_PIXELS

    /** [shader] of [input] drawn on the GPU; null when the device's shader compiler fails (the CPU renders then). */
    private fun gpu(input: Bitmap, shader: (Float, Float) -> RuntimeShader): Bitmap? {
        if (Build.VERSION.SDK_INT < AGSL_MIN_API) return null
        return try {
            draw(input, shader(input.width.toFloat(), input.height.toFloat()))
        } catch (@Suppress("TooGenericExceptionCaught") e: RuntimeException) {
            PhotosLog.w(TAG, "Shader failed, rendering on the CPU", e)
            null
        }
    }

    /** The colours with the AGSL shader (for the golden tests: whatever the picture's size). */
    @RequiresApi(AgslColor.MIN_API)
    fun shaderColor(source: Bitmap, look: ColorLook): Bitmap = draw(software(source), AgslColor.shader(look))

    /** Noise reduction with the AGSL shader (for the golden tests). */
    @RequiresApi(AgslColor.MIN_API)
    fun shaderDenoise(source: Bitmap, luminance: Double, field: SpatialEffects.BlurField?): Bitmap = draw(
        software(source),
        AgslSpatial.denoise(source.width.toFloat(), source.height.toFloat(), luminance, field),
    )

    /** Sharpness and vignette with the AGSL shader (for the golden tests). */
    @RequiresApi(AgslColor.MIN_API)
    fun shaderDetail(source: Bitmap, sharpness: Double, vignette: Double): Bitmap = draw(
        software(source),
        AgslSpatial.detail(
            source.width.toFloat(),
            source.height.toFloat(),
            sharpness,
            vignette,
            SpatialEffects.Vignette.of(source.width, source.height),
        ),
    )

    /**
     * [shader] with [source] as its picture, drawn into a new bitmap. Runtime shaders draw only on the GPU, so the
     * picture is rendered by a [HardwareRenderer] into an [ImageReader]'s buffer and copied out.
     */
    @RequiresApi(AgslColor.MIN_API)
    private fun draw(source: Bitmap, shader: RuntimeShader): Bitmap {
        val width = source.width
        val height = source.height
        val picture = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val paint = Paint().apply { this.shader = AgslColor.withInput(shader, picture) }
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

    /** The colours with [ColorLook.apply] for each pixel (Android 12 and older, small pictures). */
    fun cpuColor(source: Bitmap, look: ColorLook): Bitmap {
        val input = software(source)
        val pixels = pixelsOf(input)
        for (index in pixels.indices) {
            val pixel = pixels[index]
            val (r, g, b) = look.apply(
                (pixel shr RED_SHIFT and BYTE) / CHANNEL,
                (pixel shr GREEN_SHIFT and BYTE) / CHANNEL,
                (pixel and BYTE) / CHANNEL,
            )
            pixels[index] = (pixel ushr ALPHA_SHIFT shl ALPHA_SHIFT) or
                ((r * CHANNEL).roundToInt() shl RED_SHIFT) or
                ((g * CHANNEL).roundToInt() shl GREEN_SHIFT) or
                (b * CHANNEL).roundToInt()
        }
        return bitmapOf(pixels, input)
    }

    private fun pixelsOf(bitmap: Bitmap): IntArray = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    private fun bitmapOf(pixels: IntArray, like: Bitmap): Bitmap =
        Bitmap.createBitmap(pixels, like.width, like.height, Bitmap.Config.ARGB_8888)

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
