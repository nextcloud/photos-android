/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.editing

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import com.nextcloud.photos.core.domain.editing.ColorAdjust

/**
 * The colour adjustments on the GPU (SPEC §7.16: AGSL `RuntimeShader`, Android 13+): the same arithmetic as
 * [ColorAdjust.apply], step by step, on the picture given as the child shader `image` (sRGB values, premultiplied).
 */
@RequiresApi(AgslColor.MIN_API)
object AgslColor {
    const val MIN_API = 33

    /** The name of the picture in [SOURCE], for `RenderEffect.createRuntimeShaderEffect` and `setInputShader`. */
    const val INPUT = "image"

    /** The shader; constants as in [ColorAdjust], branches only where the CPU has them. */
    val SOURCE = """
        uniform shader image;
        uniform float exposureGain;
        uniform float brightness;
        uniform float contrast;
        uniform float saturation;
        uniform float highlights;
        uniform float shadows;
        uniform float vibrance;
        uniform float3 whiteBalance;

        const float3 LUMA = float3(${ColorAdjust.LUMA_R}, ${ColorAdjust.LUMA_G}, ${ColorAdjust.LUMA_B});

        float3 toLinear(float3 c) {
            float3 v = abs(c);
            float3 low = v / 12.92;
            float3 high = pow((v + 0.055) / 1.055, float3(2.4));
            return sign(c) * mix(low, high, step(0.040450001, v));
        }

        float3 toSrgb(float3 c) {
            float3 v = abs(c);
            float3 low = v * 12.92;
            float3 high = 1.055 * pow(v, float3(1.0 / 2.4)) - 0.055;
            return sign(c) * mix(low, high, step(0.0031308001, v));
        }

        float tone(float luma) {
            float s = clamp(luma, 0.0, 1.0);
            float lifted = luma + shadows * ${ColorAdjust.SHADOW_STRENGTH} * s * (1.0 - s) * (1.0 - s);
            float h = clamp(lifted, 0.0, 1.0);
            return lifted - highlights * ${ColorAdjust.HIGHLIGHT_STRENGTH} * h * h * (1.0 - h);
        }

        half4 main(float2 coord) {
            half4 pixel = image.eval(coord);
            float alpha = float(pixel.a);
            if (alpha <= 0.0) {
                return pixel;
            }
            float3 c = float3(pixel.rgb) / alpha;
            if (exposureGain != 1.0) {
                c = toSrgb(toLinear(c) * exposureGain);
            }
            float luma = dot(c, LUMA);
            c = ((luma + (c - luma) * saturation + brightness) - ${ColorAdjust.MID_GREY}) * contrast +
                ${ColorAdjust.MID_GREY};
            if (highlights != 0.0 || shadows != 0.0) {
                float y = dot(c, LUMA);
                float toned = tone(y);
                if (y > 0.0001) {
                    c = c * (toned / y);
                } else {
                    c = c + (toned - y);
                }
            }
            if (vibrance != 0.0) {
                float chroma = clamp(max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b)), 0.0, 1.0);
                float amount = 1.0 + vibrance * (1.0 - chroma);
                float y = dot(c, LUMA);
                c = y + (c - y) * amount;
            }
            if (whiteBalance.r != 1.0 || whiteBalance.g != 1.0 || whiteBalance.b != 1.0) {
                c = toSrgb(toLinear(c) * whiteBalance);
            }
            c = clamp(c, 0.0, 1.0);
            return half4(half3(c * alpha), half(alpha));
        }
    """.trimIndent()

    /** A shader of [adjust]; its picture is set with `setInputShader(INPUT, …)` or by a [RenderEffect]. */
    fun shader(adjust: ColorAdjust): RuntimeShader = RuntimeShader(SOURCE).apply { update(adjust) }

    /** Sets the uniforms of [adjust] (a slider moved: no new shader is compiled). */
    fun RuntimeShader.update(adjust: ColorAdjust) {
        setFloatUniform("exposureGain", adjust.exposureGain.toFloat())
        setFloatUniform("brightness", adjust.brightness.toFloat())
        setFloatUniform("contrast", adjust.contrast.toFloat())
        setFloatUniform("saturation", adjust.saturation.toFloat())
        setFloatUniform("highlights", adjust.highlights.toFloat())
        setFloatUniform("shadows", adjust.shadows.toFloat())
        setFloatUniform("vibrance", adjust.vibrance.toFloat())
        val (r, g, b) = adjust.whiteBalance
        setFloatUniform("whiteBalance", r.toFloat(), g.toFloat(), b.toFloat())
    }

    /** The adjustments as an effect on a view or a Compose layer: the live preview of the editor. */
    fun renderEffect(shader: RuntimeShader): RenderEffect = RenderEffect.createRuntimeShaderEffect(shader, INPUT)

    /** [shader] drawing [picture]. */
    fun withInput(shader: RuntimeShader, picture: Shader): RuntimeShader =
        shader.apply { setInputShader(INPUT, picture) }
}
