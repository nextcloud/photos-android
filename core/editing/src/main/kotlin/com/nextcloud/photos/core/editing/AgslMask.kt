/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.editing

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import com.nextcloud.photos.core.domain.editing.Adjustment
import com.nextcloud.photos.core.domain.editing.ColorAdjust
import com.nextcloud.photos.core.domain.editing.MaskAdjustment
import com.nextcloud.photos.core.domain.editing.MaskBlend
import com.nextcloud.photos.core.editing.AgslColor.setAdjust

/**
 * One mask on the GPU (SPEC §7.16, docs/EDIT-FORMAT.md §4.6), the same arithmetic as [MaskBlend]: the mask's
 * adjustments ([AgslColor.ADJUST]) and sharpness on the picture `image`, blended with it where the mask `mask` (a grey
 * bitmap, [EditMasks.bitmap], scaled over the picture and read bilinearly) covers it. A pass of its own, as
 * sharpness reads the neighbours.
 */
@RequiresApi(AgslColor.MIN_API)
object AgslMask {
    private const val MASK = "mask"

    val SOURCE = """
        uniform shader image;
        uniform shader mask;
        uniform float2 size;
        uniform float sharpness;
        uniform float invert;
        ${AgslColor.ADJUST}

        float3 adjusted(float2 coord) {
            half4 pixel = image.eval(clamp(coord, float2(0.5), size - 0.5));
            float alpha = max(float(pixel.a), 0.0001);
            return adjust(float3(pixel.rgb) / alpha);
        }

        half4 main(float2 coord) {
            half4 pixel = image.eval(coord);
            float alpha = float(pixel.a);
            if (alpha <= 0.0) {
                return pixel;
            }
            float covered = float(mask.eval(coord).r);
            if (invert > 0.0) {
                covered = 1.0 - covered;
            }
            if (covered <= 0.0) {
                return pixel;
            }
            float3 c = float3(pixel.rgb) / alpha;
            float3 a = adjust(c);
            if (sharpness > 0.0) {
                float blurred = 0.0;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        float weight = (dx == 0 ? 2.0 : 1.0) * (dy == 0 ? 2.0 : 1.0);
                        blurred += weight * dot(adjusted(coord + float2(float(dx), float(dy))), LUMA);
                    }
                }
                a = clamp(a + sharpness * (dot(a, LUMA) - blurred / 16.0), 0.0, 1.0);
            }
            c = c + covered * (a - c);
            return half4(half3(c * alpha), half(alpha));
        }
    """.trimIndent()

    /** The shader of [mask] over a picture of [width] × [height], covered where [field] is (see [setMask]). */
    fun shader(width: Float, height: Float, mask: MaskAdjustment, field: Bitmap, invert: Boolean): RuntimeShader =
        RuntimeShader(SOURCE).apply { setMask(width, height, mask, field, invert) }

    /** Sets the uniforms of the mask shader: [field] (a grey bitmap, red = coverage) is stretched over the picture. */
    fun RuntimeShader.setMask(width: Float, height: Float, mask: MaskAdjustment, field: Bitmap, invert: Boolean) {
        setFloatUniform("size", width, height)
        setFloatUniform("sharpness", mask[Adjustment.SHARPNESS].toFloat())
        setFloatUniform("invert", if (invert) 1f else 0f)
        setAdjust(ColorAdjust.of(mask.edits))
        val shader = BitmapShader(field, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_LINEAR
            setLocalMatrix(Matrix().apply { setScale(width / field.width, height / field.height) })
        }
        setInputShader(MASK, shader)
    }
}
