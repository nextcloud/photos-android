/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.editing

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import com.nextcloud.photos.core.domain.editing.ColorAdjust
import com.nextcloud.photos.core.domain.editing.SpatialEffects
import kotlin.math.PI

/**
 * Noise reduction, sharpness and vignette on the GPU (SPEC §7.16), the same arithmetic as [SpatialEffects]. Each is a
 * shader of the picture `image` that also reads its neighbours, so it is a pass of its own: as a render effect in a
 * chain (the editor), or drawn into a bitmap.
 */
@RequiresApi(AgslColor.MIN_API)
object AgslSpatial {
    private const val FIELD = "field"

    /** Noise reduction: the colour blend with the blurred field, then the luminance smoothing of [SpatialEffects]. */
    val DENOISE = """
        uniform shader image;
        uniform shader field;
        uniform float2 size;
        uniform float fieldScale;
        uniform float useField;
        uniform float threshold;

        const float3 LUMA = float3(${ColorAdjust.LUMA_R}, ${ColorAdjust.LUMA_G}, ${ColorAdjust.LUMA_B});
        const float3 BLEND = float3(0.3, 0.59, 0.11);

        float3 color(float2 coord) {
            half4 pixel = image.eval(clamp(coord, float2(0.5), size - 0.5));
            float alpha = max(float(pixel.a), 0.0001);
            return float3(pixel.rgb) / alpha;
        }

        float3 colorBlend(float3 source, float3 backdrop) {
            float3 c = source + (dot(backdrop, BLEND) - dot(source, BLEND));
            float l = dot(c, BLEND);
            float n = min(c.r, min(c.g, c.b));
            float x = max(c.r, max(c.g, c.b));
            if (n < 0.0) { c = l + (c - l) * l / (l - n); }
            if (x > 1.0) { c = l + (c - l) * (1.0 - l) / (x - l); }
            return clamp(c, 0.0, 1.0);
        }

        half4 main(float2 coord) {
            half4 pixel = image.eval(coord);
            float alpha = float(pixel.a);
            if (alpha <= 0.0) {
                return pixel;
            }
            float3 original = float3(pixel.rgb) / alpha;
            float3 c = original;
            if (useField > 0.0) {
                c = colorBlend(float3(field.eval(coord * fieldScale).rgb), original);
            }
            if (threshold > 0.0) {
                float center = dot(original, LUMA);
                float sum = 0.0;
                float weights = 0.0;
                for (int dy = -${SpatialEffects.LUMA_WINDOW}; dy <= ${SpatialEffects.LUMA_WINDOW}; dy++) {
                    for (int dx = -${SpatialEffects.LUMA_WINDOW}; dx <= ${SpatialEffects.LUMA_WINDOW}; dx++) {
                        float value = dot(color(coord + float2(float(dx), float(dy))), LUMA);
                        float weight = max(0.0, 1.0 - abs(value - center) / threshold);
                        sum += weight * value;
                        weights += weight;
                    }
                }
                c = c + (sum / weights - center);
            }
            c = clamp(c, 0.0, 1.0);
            return half4(half3(c * alpha), half(alpha));
        }
    """.trimIndent()

    /** Sharpness (unsharp mask on the luma, a 3 × 3 binomial blur), then the vignette in linear light. */
    val DETAIL = """
        uniform shader image;
        uniform float2 size;
        uniform float sharpness;
        uniform float vignette;
        uniform float2 center;
        uniform float radius;

        const float3 LUMA = float3(${ColorAdjust.LUMA_R}, ${ColorAdjust.LUMA_G}, ${ColorAdjust.LUMA_B});

        ${AgslColor.TRANSFER}

        float luma(float2 coord) {
            half4 pixel = image.eval(clamp(coord, float2(0.5), size - 0.5));
            float alpha = max(float(pixel.a), 0.0001);
            return dot(float3(pixel.rgb) / alpha, LUMA);
        }

        half4 main(float2 coord) {
            half4 pixel = image.eval(coord);
            float alpha = float(pixel.a);
            if (alpha <= 0.0) {
                return pixel;
            }
            float3 c = float3(pixel.rgb) / alpha;
            if (sharpness > 0.0) {
                float blurred = 0.0;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        float weight = (dx == 0 ? 2.0 : 1.0) * (dy == 0 ? 2.0 : 1.0);
                        blurred += weight * luma(coord + float2(float(dx), float(dy)));
                    }
                }
                c = c + sharpness * (dot(c, LUMA) - blurred / 16.0);
            }
            if (vignette > 0.0) {
                float d = clamp(distance(coord, center) / radius, 0.0, 1.0);
                float k = cos(d * ${PI / 4});
                float factor = 1.0 - vignette * ${SpatialEffects.VIGNETTE_STRENGTH} * (1.0 - k * k * k * k);
                c = toSrgb(toLinear(clamp(c, 0.0, 1.0)) * factor);
            }
            c = clamp(c, 0.0, 1.0);
            return half4(half3(c * alpha), half(alpha));
        }
    """.trimIndent()

    /**
     * The noise reduction shader for a picture of [width] × [height] with luminance [strength] and the colour [field]
     * ([SpatialEffects.blurField]); [scale] is the field's source pixels per picture pixel (the editor's layer is the
     * picture scaled).
     */
    fun denoise(
        width: Float,
        height: Float,
        strength: Double,
        field: SpatialEffects.BlurField?,
        scale: Float = 1f,
    ): RuntimeShader = RuntimeShader(DENOISE).apply { setDenoise(width, height, strength, field, scale) }

    /** Sets the uniforms of the noise reduction shader (see [denoise]). */
    fun RuntimeShader.setDenoise(
        width: Float,
        height: Float,
        strength: Double,
        field: SpatialEffects.BlurField?,
        scale: Float = 1f,
    ) {
        setFloatUniform("size", width, height)
        setFloatUniform("threshold", (strength.coerceIn(0.0, 1.0) * SpatialEffects.LUMA_THRESHOLD).toFloat())
        setFloatUniform("useField", if (field != null) 1f else 0f)
        val bitmap = field?.let { Bitmap.createBitmap(it.pixels, it.width, it.height, Bitmap.Config.ARGB_8888) }
            ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        setFloatUniform("fieldScale", scale / (field?.scale ?: 1))
        setInputShader(
            FIELD,
            BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            },
        )
    }

    /** The sharpness and vignette shader for a picture of [width] × [height] (vignette around [vignetteAt]). */
    fun detail(
        width: Float,
        height: Float,
        sharpness: Double,
        vignette: Double,
        vignetteAt: SpatialEffects.Vignette,
    ): RuntimeShader = RuntimeShader(DETAIL).apply { setDetail(width, height, sharpness, vignette, vignetteAt) }

    /** Sets the uniforms of the sharpness and vignette shader (see [detail]). */
    fun RuntimeShader.setDetail(
        width: Float,
        height: Float,
        sharpness: Double,
        vignette: Double,
        vignetteAt: SpatialEffects.Vignette,
    ) {
        setFloatUniform("size", width, height)
        setFloatUniform("sharpness", sharpness.toFloat())
        setFloatUniform("vignette", vignette.toFloat())
        setFloatUniform("center", vignetteAt.centerX.toFloat(), vignetteAt.centerY.toFloat())
        setFloatUniform("radius", vignetteAt.radius.toFloat())
    }
}
