/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.editing

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import com.nextcloud.photos.core.domain.editing.ColorAdjust
import com.nextcloud.photos.core.domain.editing.ColorBand
import com.nextcloud.photos.core.domain.editing.ColorLook
import com.nextcloud.photos.core.domain.editing.ColorMixer
import com.nextcloud.photos.core.domain.editing.ToneCurves
import kotlin.math.roundToInt

/**
 * The first Android version with AGSL (`RuntimeShader`), Android 13. Outside the shader objects, so version checks can
 * read it without lint taking that for a use of an API 33 class (NewApi).
 */
const val AGSL_MIN_API = Build.VERSION_CODES.TIRAMISU

/**
 * The colours on the GPU (SPEC §7.16: AGSL `RuntimeShader`, Android 13+): the same arithmetic as [ColorLook.apply],
 * step by step (adjustments, curves, colour mixer, filter), on the picture given as the child shader `image` (sRGB
 * values, premultiplied). The curves are a lookup table bitmap (`tables`: row 0 the photo's curves, row 1 the
 * filter's).
 */
@RequiresApi(AgslColor.MIN_API)
object AgslColor {
    const val MIN_API = AGSL_MIN_API

    /** The name of the picture in the shaders, for `RenderEffect.createRuntimeShaderEffect` and `setInputShader`. */
    const val INPUT = "image"
    private const val TABLES = "tables"
    private const val CHANNEL = 255.0
    private const val ALPHA_SHIFT = 24
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8
    private const val OPAQUE = 0xFF

    /** sRGB transfer functions, shared by the shaders. */
    internal val TRANSFER = """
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
    """.trimIndent()

    /**
     * The adjustments of [ColorAdjust.apply] as a function `adjust` of sRGB values, with their uniforms (set by
     * [setAdjust]); shared by the colour shader and the mask shader ([AgslMask]). Also defines `LUMA` and the
     * transfer functions.
     */
    internal val ADJUST = """
        uniform float exposureGain;
        uniform float brightness;
        uniform float contrast;
        uniform float saturation;
        uniform float highlights;
        uniform float shadows;
        uniform float vibrance;
        uniform float3 whiteBalance;

        const float3 LUMA = float3(${ColorAdjust.LUMA_R}, ${ColorAdjust.LUMA_G}, ${ColorAdjust.LUMA_B});

        $TRANSFER

        float tone(float luma) {
            float s = clamp(luma, 0.0, 1.0);
            float lifted = luma + shadows * ${ColorAdjust.SHADOW_STRENGTH} * s * (1.0 - s) * (1.0 - s);
            float h = clamp(lifted, 0.0, 1.0);
            return lifted - highlights * ${ColorAdjust.HIGHLIGHT_STRENGTH} * h * h * (1.0 - h);
        }

        float3 adjust(float3 color) {
            float3 c = color;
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
            return clamp(c, 0.0, 1.0);
        }
    """.trimIndent()

    /** The shader; constants as in [ColorAdjust], [ColorMixer] and [ToneCurves], branches where the CPU has them. */
    val SOURCE = """
        uniform shader image;
        uniform shader tables;
        $ADJUST
        uniform float hasCurves;
        uniform float hasMixer;
        uniform float3 mixer0;
        uniform float3 mixer1;
        uniform float3 mixer2;
        uniform float3 mixer3;
        uniform float3 mixer4;
        uniform float3 mixer5;
        uniform float3 mixer6;
        uniform float3 mixer7;
        uniform float hasFilter;
        uniform float filterSaturation;
        uniform float3 filterGains;
        uniform float hasFilterCurves;

        const float LAST = ${ToneCurves.TABLE_SIZE - 1}.0;

        float level(float value, int channel, float row) {
            float x = floor(clamp(value, 0.0, 1.0) * LAST + 0.5) + 0.5;
            half4 entry = tables.eval(float2(x, row + 0.5));
            if (channel == 0) { return float(entry.r); }
            if (channel == 1) { return float(entry.g); }
            return float(entry.b);
        }

        float3 curve(float3 c, float row) {
            return float3(level(c.r, 0, row), level(c.g, 1, row), level(c.b, 2, row));
        }

        float centre(int i) {
            ${ColorBand.entries.mapIndexed { i, band -> "if (i == $i) { return ${band.hue}; }" }.joinToString(" ")}
            return 360.0;
        }

        float3 band(int i) {
            if (i == 0) { return mixer0; }
            if (i == 1) { return mixer1; }
            if (i == 2) { return mixer2; }
            if (i == 3) { return mixer3; }
            if (i == 4) { return mixer4; }
            if (i == 5) { return mixer5; }
            if (i == 6) { return mixer6; }
            return mixer7;
        }

        float3 toHsl(float3 c) {
            float maximum = max(c.r, max(c.g, c.b));
            float minimum = min(c.r, min(c.g, c.b));
            float l = (maximum + minimum) / 2.0;
            float delta = maximum - minimum;
            if (delta <= 0.0) { return float3(0.0, 0.0, l); }
            float s = delta / (1.0 - abs(2.0 * l - 1.0));
            float h;
            if (maximum == c.r) {
                h = mod((c.g - c.b) / delta, 6.0);
            } else if (maximum == c.g) {
                h = (c.b - c.r) / delta + 2.0;
            } else {
                h = (c.r - c.g) / delta + 4.0;
            }
            return float3(mod(h * 60.0, 360.0), min(1.0, s), l);
        }

        float3 fromHsl(float hue, float s, float l) {
            float h = mod(hue, 360.0) / 60.0;
            float chroma = (1.0 - abs(2.0 * l - 1.0)) * s;
            float x = chroma * (1.0 - abs(mod(h, 2.0) - 1.0));
            float m = l - chroma / 2.0;
            float3 c;
            if (h < 1.0) { c = float3(chroma, x, 0.0); }
            else if (h < 2.0) { c = float3(x, chroma, 0.0); }
            else if (h < 3.0) { c = float3(0.0, chroma, x); }
            else if (h < 4.0) { c = float3(0.0, x, chroma); }
            else if (h < 5.0) { c = float3(x, 0.0, chroma); }
            else { c = float3(chroma, 0.0, x); }
            return clamp(c + m, 0.0, 1.0);
        }

        float3 mix8(float3 c) {
            float3 hsl = toHsl(c);
            if (hsl.y <= ${ColorMixer.GREY}) { return c; }
            float3 change = float3(0.0);
            for (int i = 0; i < 8; i++) {
                float start = centre(i);
                float end = centre(i + 1);
                if (hsl.x >= start && hsl.x < end) {
                    float t = (hsl.x - start) / (end - start);
                    change = band(i) * (1.0 - t) + band(i == 7 ? 0 : i + 1) * t;
                }
            }
            float hue = hsl.x + change.x * ${ColorMixer.MAXIMUM_HUE_SHIFT};
            float s = clamp(hsl.y * (1.0 + change.y), 0.0, 1.0);
            float room = change.z > 0.0 ? 1.0 - hsl.z : hsl.z;
            float l = clamp(hsl.z + change.z * ${ColorMixer.LUMINANCE_STRENGTH} * hsl.y * room, 0.0, 1.0);
            return fromHsl(hue, s, l);
        }

        half4 main(float2 coord) {
            half4 pixel = image.eval(coord);
            float alpha = float(pixel.a);
            if (alpha <= 0.0) {
                return pixel;
            }
            float3 c = adjust(float3(pixel.rgb) / alpha);
            if (hasCurves > 0.0) {
                c = curve(c, 0.0);
            }
            if (hasMixer > 0.0) {
                c = mix8(c);
            }
            if (hasFilter > 0.0) {
                float y = dot(c, LUMA);
                c = clamp((y + (c - y) * filterSaturation) * filterGains, 0.0, 1.0);
                if (hasFilterCurves > 0.0) {
                    c = curve(c, 1.0);
                }
            }
            return half4(half3(c * alpha), half(alpha));
        }
    """.trimIndent()

    /** A shader of [look]; its picture is set with `setInputShader(INPUT, …)` or by a [RenderEffect]. */
    fun shader(look: ColorLook): RuntimeShader = RuntimeShader(SOURCE).apply { update(look) }

    /** Sets the uniforms and tables of [look] (a slider moved: no new shader is compiled). */
    fun RuntimeShader.update(look: ColorLook) {
        setAdjust(look.adjust)
        setFloatUniform("hasCurves", if (look.curvesTable != null) 1f else 0f)
        setFloatUniform("hasMixer", if (look.mixer.isIdentity) 0f else 1f)
        ColorBand.entries.forEachIndexed { index, band ->
            val values = look.mixer[band]
            setFloatUniform(
                "mixer$index",
                values.hue.toFloat(),
                values.saturation.toFloat(),
                values.luminance.toFloat(),
            )
        }
        val filter = look.filter.look
        setFloatUniform("hasFilter", if (filter.isIdentity) 0f else 1f)
        setFloatUniform("filterSaturation", filter.saturation.toFloat())
        setFloatUniform(
            "filterGains",
            filter.gains.first.toFloat(),
            filter.gains.second.toFloat(),
            filter.gains.third.toFloat(),
        )
        setFloatUniform("hasFilterCurves", if (look.filterTable != null) 1f else 0f)
        setInputShader(TABLES, tables(look))
    }

    /** Sets the uniforms of [ADJUST]. */
    internal fun RuntimeShader.setAdjust(adjust: ColorAdjust) {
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

    /** The curves of [look] (row 0) and of its filter (row 1) as a bitmap, read texel by texel. */
    private fun tables(look: ColorLook): Shader {
        val size = ToneCurves.TABLE_SIZE
        val pixels = IntArray(size * 2)
        fun fill(table: FloatArray?, row: Int) {
            for (index in 0 until size) {
                val level = index / (size - 1.0)
                fun value(channel: Int) =
                    ((table?.get(index * ToneCurves.CHANNELS + channel)?.toDouble() ?: level) * CHANNEL).roundToInt()
                pixels[row * size + index] = (OPAQUE shl ALPHA_SHIFT) or (value(0) shl RED_SHIFT) or
                    (value(1) shl GREEN_SHIFT) or value(2)
            }
        }
        fill(look.curvesTable, 0)
        fill(look.filterTable, 1)
        val bitmap = Bitmap.createBitmap(pixels, size, 2, Bitmap.Config.ARGB_8888)
        return BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_NEAREST
        }
    }

    /** The colours as an effect on a view or a Compose layer: the live preview of the editor. */
    fun renderEffect(shader: RuntimeShader): RenderEffect = RenderEffect.createRuntimeShaderEffect(shader, INPUT)

    /** [shader] drawing [picture]. */
    fun withInput(shader: RuntimeShader, picture: Shader): RuntimeShader =
        shader.apply { setInputShader(INPUT, picture) }
}
