/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

import kotlin.math.roundToInt

/**
 * Applying a mask (docs/EDIT-FORMAT.md §4.6, as iOS `EditMasks.apply`): the mask's adjustments on the whole picture —
 * the colour adjustments of [ColorAdjust], then sharpness as [SpatialEffects.detail] does it — then blended,
 * `out = mask × adjusted + (1 − mask) × current`. The reference the GPU shader and the CPU renderer are tested against.
 */
object MaskBlend {
    private const val CHANNEL = 255.0
    private const val BYTE = 0xFF
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8
    private const val ALPHA_SHIFT = 24

    /**
     * [mask]'s adjustments on packed ARGB [pixels] ([width] × [height]) where [field] covers them ([field] scaled to
     * the picture; [invert]: where it does not). A new array; [pixels] stays.
     */
    @Suppress("NestedBlockDepth") // each pixel
    fun apply(
        pixels: IntArray,
        width: Int,
        height: Int,
        mask: MaskAdjustment,
        field: MaskField,
        invert: Boolean = false,
    ): IntArray {
        val adjust = ColorAdjust.of(mask.edits)
        val sharpness = mask[Adjustment.SHARPNESS]
        val red = DoubleArray(pixels.size)
        val green = DoubleArray(pixels.size)
        val blue = DoubleArray(pixels.size)
        for (index in pixels.indices) {
            val pixel = pixels[index]
            val (r, g, b) = adjust.apply(
                (pixel shr RED_SHIFT and BYTE) / CHANNEL,
                (pixel shr GREEN_SHIFT and BYTE) / CHANNEL,
                (pixel and BYTE) / CHANNEL,
            )
            red[index] = r
            green[index] = g
            blue[index] = b
        }
        val lumas = if (sharpness > 0) {
            DoubleArray(pixels.size) {
                ColorAdjust.LUMA_R * red[it] + ColorAdjust.LUMA_G * green[it] + ColorAdjust.LUMA_B * blue[it]
            }
        } else {
            null
        }
        val out = IntArray(pixels.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                val pixel = pixels[index]
                val covered = field.sample(x, y, width, height).let { if (invert) 1 - it else it }
                if (covered <= 0) {
                    out[index] = pixel
                    continue
                }
                var r = red[index]
                var g = green[index]
                var b = blue[index]
                if (lumas != null) {
                    val delta = sharpness * (lumas[index] - SpatialEffects.blurredLuma(lumas, width, height, x, y))
                    r = (r + delta).coerceIn(0.0, 1.0)
                    g = (g + delta).coerceIn(0.0, 1.0)
                    b = (b + delta).coerceIn(0.0, 1.0)
                }
                fun blend(current: Int, adjusted: Double): Int {
                    val value = current / CHANNEL
                    return ((value + covered * (adjusted - value)) * CHANNEL).roundToInt().coerceIn(0, BYTE)
                }
                out[index] = (pixel ushr ALPHA_SHIFT shl ALPHA_SHIFT) or
                    (blend(pixel shr RED_SHIFT and BYTE, r) shl RED_SHIFT) or
                    (blend(pixel shr GREEN_SHIFT and BYTE, g) shl GREEN_SHIFT) or
                    blend(pixel and BYTE, b)
            }
        }
        return out
    }
}
