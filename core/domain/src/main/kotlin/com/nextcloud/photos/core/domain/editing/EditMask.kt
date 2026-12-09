/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

/**
 * The part of the photo a mask adjusts (docs/EDIT-FORMAT.md §4.6, as iOS `MaskAdjustment.Target`), by its name in the
 * recipe. Only the kind is stored, never the mask: each app finds it on the device when it renders.
 */
enum class MaskTarget(val key: String) {
    /** The main subjects (people, pets, objects in front). */
    SUBJECT("subject"),

    /** Everything but the subject (the whole picture when there is no subject). */
    BACKGROUND("background"),

    /** The sky: a colour, smoothness and position heuristic. */
    SKY("sky"),

    /** All people. */
    PEOPLE("people"),
    ;

    /** The segmentation that finds this part: the background is the subject's inverse (as iOS `EditMasks.mask`). */
    val segmentation: MaskTarget get() = if (this == BACKGROUND) SUBJECT else this

    companion object {
        fun of(key: String?): MaskTarget? = entries.firstOrNull { it.key == key }
    }
}

/**
 * The adjustments of one part of the photo (docs/EDIT-FORMAT.md §3.2 `masks`, §4.6, as iOS `MaskAdjustment`): the
 * subject, the background, the sky or the people, or everything but that part when [inverted]. Its adjustments have
 * the names, ranges and unchanged values of the photo's own ([ADJUSTMENTS]).
 */
data class MaskAdjustment(
    val target: MaskTarget,
    val inverted: Boolean = false,
    /** Values of [ADJUSTMENTS]; a missing one is unchanged. */
    val adjustments: Map<Adjustment, Double> = emptyMap(),
) {
    operator fun get(adjustment: Adjustment): Double = adjustments[adjustment] ?: adjustment.neutral

    /** The same mask with [adjustment] at [value] (clamped; the neutral value removes it). Not a mask's: unchanged. */
    fun with(adjustment: Adjustment, value: Double): MaskAdjustment {
        if (adjustment !in ADJUSTMENTS) return this
        val clamped = adjustment.clamp(value)
        return copy(
            adjustments = if (clamped == adjustment.neutral) {
                adjustments - adjustment
            } else {
                adjustments + (adjustment to clamped)
            },
        )
    }

    /** No adjustment is set: the mask changes nothing (and is no mask, EDIT-FORMAT §3.2). */
    val isIdentity: Boolean get() = adjustments.all { (key, value) -> value == key.neutral }

    /** The mask's adjustments as photo edits, for the renderer (as iOS `MaskAdjustment.edits`). */
    val edits: PhotoEdits get() = PhotoEdits(adjustments = adjustments.filter { (key, value) -> value != key.neutral })

    /** Where the mask's adjustments go, as a factor of the segmentation's mask: inverted for the background. */
    val invertsSegmentation: Boolean get() = (target == MaskTarget.BACKGROUND) != inverted

    companion object {
        /** Most masks a recipe applies (each runs a segmentation); more in a file are ignored (as iOS). */
        const val MAXIMUM = 8

        /** The adjustments a mask has, in iOS's order (`MaskAdjustment.adjustments`). */
        val ADJUSTMENTS = listOf(
            Adjustment.EXPOSURE,
            Adjustment.BRIGHTNESS,
            Adjustment.CONTRAST,
            Adjustment.HIGHLIGHTS,
            Adjustment.SHADOWS,
            Adjustment.SATURATION,
            Adjustment.VIBRANCE,
            Adjustment.WARMTH,
            Adjustment.TINT,
            Adjustment.SHARPNESS,
        )

        private const val STARTED_EXPOSURE = 0.2
        private const val STARTED_SATURATION = 1.15

        /** A new mask starts with a visible change, so the user sees at once what it covers (as iOS `started`). */
        fun started(target: MaskTarget): MaskAdjustment = when (target) {
            MaskTarget.SUBJECT, MaskTarget.PEOPLE -> MaskAdjustment(target).with(Adjustment.EXPOSURE, STARTED_EXPOSURE)
            MaskTarget.BACKGROUND -> MaskAdjustment(target).with(Adjustment.EXPOSURE, -STARTED_EXPOSURE)
            MaskTarget.SKY -> MaskAdjustment(target).with(Adjustment.SATURATION, STARTED_SATURATION)
        }
    }
}
