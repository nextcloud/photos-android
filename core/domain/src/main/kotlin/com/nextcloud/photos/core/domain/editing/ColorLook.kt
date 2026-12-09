/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

/**
 * Everything of a recipe that changes each pixel by itself (docs/EDIT-FORMAT.md §4.1 steps 4–8 without the masks,
 * sharpness and vignette): the adjustments ([ColorAdjust]), the curves (§4.4), the colour mixer (§4.5) and the filter
 * (§4.7), in that order. [apply] is the reference the GPU shader and the CPU renderer are tested against.
 */
data class ColorLook(
    val adjust: ColorAdjust = ColorAdjust(),
    val curves: ToneCurves = ToneCurves(),
    val mixer: ColorMixer = ColorMixer(),
    val filter: PhotoFilter = PhotoFilter.NONE,
) {
    val isIdentity: Boolean
        get() = adjust.isIdentity && curves.isIdentity && mixer.isIdentity && filter.look.isIdentity

    /** The curves' table (RGB interleaved, [ToneCurves.TABLE_SIZE] levels), or null when they change nothing. */
    val curvesTable: FloatArray? by lazy { if (curves.isIdentity) null else curves.table() }

    /** The filter's curves as a table, or null when it has none. */
    val filterTable: FloatArray? by lazy { filter.look.curves.takeUnless { it.isIdentity }?.table() }

    /** Everything but the filter: what comes before the masks (EDIT-FORMAT §4.1 steps 4–6). */
    val withoutFilter: ColorLook get() = copy(filter = PhotoFilter.NONE)

    /** Only the filter: what comes after the masks (EDIT-FORMAT §4.1 step 8). */
    val filterOnly: ColorLook get() = ColorLook(filter = filter)

    /** One pixel, sRGB values 0…1 in, sRGB values 0…1 out. */
    fun apply(red: Double, green: Double, blue: Double): Triple<Double, Double, Double> {
        var (r, g, b) = adjust.apply(red, green, blue)
        curvesTable?.let { table ->
            r = ToneCurves.sample(table, 0, r)
            g = ToneCurves.sample(table, 1, g)
            b = ToneCurves.sample(table, 2, b)
        }
        if (!mixer.isIdentity) {
            val mixed = mixer.map(r, g, b)
            r = mixed.first
            g = mixed.second
            b = mixed.third
        }
        val look = filter.look
        if (!look.isIdentity) {
            val luma = ColorAdjust.LUMA_R * r + ColorAdjust.LUMA_G * g + ColorAdjust.LUMA_B * b
            r = ((luma + (r - luma) * look.saturation) * look.gains.first).coerceIn(0.0, 1.0)
            g = ((luma + (g - luma) * look.saturation) * look.gains.second).coerceIn(0.0, 1.0)
            b = ((luma + (b - luma) * look.saturation) * look.gains.third).coerceIn(0.0, 1.0)
            filterTable?.let { table ->
                r = ToneCurves.sample(table, 0, r)
                g = ToneCurves.sample(table, 1, g)
                b = ToneCurves.sample(table, 2, b)
            }
        }
        return Triple(r, g, b)
    }

    companion object {
        fun of(edits: PhotoEdits) = ColorLook(
            adjust = ColorAdjust.of(edits),
            curves = edits.curves,
            mixer = edits.colorMixer,
            filter = edits.filter,
        )
    }
}
