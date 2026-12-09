/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

/**
 * The filters of a recipe (docs/EDIT-FORMAT.md §4.7, as iOS `PhotoEdits.Filter`), by their name in the recipe. The iOS
 * app renders them with Core Image's photo effects (named here); this app approximates each look with a [look]: a
 * saturation and channel gains on sRGB values, then tone curves, as EDIT-FORMAT §4.7 allows ("a similar look").
 */
@Suppress("MagicNumber") // the looks themselves
enum class PhotoFilter(val key: String, val coreImage: String?, val look: FilterLook) {
    NONE("none", null, FilterLook()),

    /** `CIPhotoEffectChrome`: richer colours and a little more contrast. */
    VIVID(
        "vivid",
        "CIPhotoEffectChrome",
        FilterLook(
            saturation = 1.25,
            curves = ToneCurves(rgb = ToneCurve.of(0.0 to 0.0, 0.25 to 0.22, 0.75 to 0.8, 1.0 to 1.0)),
        ),
    ),

    /** `CIPhotoEffectTransfer`: warm, slightly faded, as old prints. */
    VIVID_WARM(
        "vividWarm",
        "CIPhotoEffectTransfer",
        FilterLook(
            saturation = 1.1,
            gains = Triple(1.05, 1.0, 0.86),
            curves = ToneCurves(
                rgb = ToneCurve.of(0.0 to 0.03, 0.5 to 0.52, 1.0 to 0.98),
                red = ToneCurve.of(0.0 to 0.04, 1.0 to 1.0),
            ),
        ),
    ),

    /** `CIPhotoEffectProcess`: cool, blue shadows. */
    VIVID_COOL(
        "vividCool",
        "CIPhotoEffectProcess",
        FilterLook(
            saturation = 1.05,
            gains = Triple(0.92, 1.0, 1.06),
            curves = ToneCurves(
                rgb = ToneCurve.of(0.0 to 0.02, 0.25 to 0.22, 0.75 to 0.79, 1.0 to 1.0),
                blue = ToneCurve.of(0.0 to 0.08, 1.0 to 1.0),
            ),
        ),
    ),

    /** `CIPhotoEffectFade`: washed-out colours, lifted blacks. */
    DRAMATIC(
        "dramatic",
        "CIPhotoEffectFade",
        FilterLook(
            saturation = 0.72,
            curves = ToneCurves(rgb = ToneCurve.of(0.0 to 0.1, 0.5 to 0.5, 1.0 to 0.93)),
        ),
    ),

    /** `CIPhotoEffectMono`: black and white. */
    MONO("mono", "CIPhotoEffectMono", FilterLook(saturation = 0.0)),

    /** `CIPhotoEffectTonal`: black and white, soft, a wide range of greys. */
    SILVERTONE(
        "silvertone",
        "CIPhotoEffectTonal",
        FilterLook(saturation = 0.0, curves = ToneCurves(rgb = ToneCurve.of(0.0 to 0.05, 0.5 to 0.53, 1.0 to 0.96))),
    ),

    /** `CIPhotoEffectNoir`: black and white with hard contrast. */
    NOIR(
        "noir",
        "CIPhotoEffectNoir",
        FilterLook(
            saturation = 0.0,
            curves = ToneCurves(rgb = ToneCurve.of(0.0 to 0.0, 0.2 to 0.1, 0.5 to 0.5, 0.8 to 0.92, 1.0 to 1.0)),
        ),
    ),
    ;

    companion object {
        /** The filter of a recipe's name; a name this version does not know is no filter (as iOS). */
        fun of(key: String?): PhotoFilter = entries.firstOrNull { it.key == key } ?: NONE
    }
}

/**
 * How a filter changes one colour (sRGB values 0…1): mixed with its Rec. 709 luma by [saturation] (0: grey), times
 * [gains] per channel, then [curves].
 */
data class FilterLook(
    val saturation: Double = 1.0,
    val gains: Triple<Double, Double, Double> = Triple(1.0, 1.0, 1.0),
    val curves: ToneCurves = ToneCurves(),
) {
    val isIdentity: Boolean get() = saturation == 1.0 && gains == Triple(1.0, 1.0, 1.0) && curves.isIdentity
}
