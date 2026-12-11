/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.editing

/**
 * Crop presets (as iOS `PhotoEdits.Aspect`), by their name in the recipe. [FREE] and [ORIGINAL] fix no ratio of their
 * own: a free crop has none, "Original" the photo's.
 */
@Suppress("MagicNumber") // the ratios themselves
enum class CropAspect(val key: String, private val ratio: Double?) {
    FREE("free", null),
    ORIGINAL("original", null),
    SQUARE("square", 1.0),
    FOUR_THREE("4:3", 4.0 / 3.0),
    SIXTEEN_NINE("16:9", 16.0 / 9.0),
    THREE_TWO("3:2", 3.0 / 2.0),
    ;

    /**
     * The pixel aspect (width over height) on a picture of [width] × [height]: ratios follow the picture's orientation
     * (4:3 on a landscape picture, 3:4 on a portrait one); null for a free crop.
     */
    fun pixelAspect(width: Double, height: Double): Double? {
        if (width <= 0 || height <= 0) return null
        if (this == ORIGINAL) return width / height
        val ratio = ratio ?: return null
        return if (width >= height) ratio else 1 / ratio
    }

    companion object {
        fun of(key: String?): CropAspect? = entries.firstOrNull { it.key == key }
    }
}

/**
 * The colour and tone sliders of a recipe's `adjustments` this app renders (docs/EDIT-FORMAT.md §3.2), with the value
 * that means "unchanged" and their range. The names are the recipe's keys.
 */
@Suppress("MagicNumber") // the ranges of EDIT-FORMAT.md §3.2
enum class Adjustment(val key: String, val neutral: Double, val min: Double, val max: Double) {
    EXPOSURE("exposure", 0.0, -2.0, 2.0),
    BRIGHTNESS("brightness", 0.0, -0.5, 0.5),
    CONTRAST("contrast", 1.0, 0.5, 1.5),
    HIGHLIGHTS("highlights", 1.0, 0.0, 1.0),
    SHADOWS("shadows", 0.0, -1.0, 1.0),
    SATURATION("saturation", 1.0, 0.0, 2.0),
    VIBRANCE("vibrance", 0.0, -1.0, 1.0),
    WARMTH("warmth", 0.0, -1.0, 1.0),
    TINT("tint", 0.0, -1.0, 1.0),
    SHARPNESS("sharpness", 0.0, 0.0, 2.0),
    VIGNETTE("vignette", 0.0, 0.0, 2.0),

    /** Luminance noise reduction (version 2). */
    NOISE_REDUCTION("noiseReduction", 0.0, 0.0, 1.0),

    /** Colour noise reduction, blotches of colour (version 2). */
    COLOR_NOISE_REDUCTION("colorNoiseReduction", 0.0, 0.0, 1.0),
    ;

    fun clamp(value: Double): Double = value.coerceIn(min, max)
}

/**
 * The edit of one photo as far as this app knows it (SPEC §7.16, as iOS `PhotoEdits`): geometry, auto-enhance,
 * the adjustments of [Adjustment], the filter, curves, colour mixer, masks and removed objects. What else a recipe
 * holds (RAW and Live settings of the iOS app, keys of a newer version) stays in [EditRecipe]'s JSON and is written
 * back unchanged.
 */
data class PhotoEdits(
    /** Quarter turns clockwise, 0…3. */
    val rotation: Int = 0,
    /** Degrees, −45…45, positive turns counterclockwise as seen. */
    val straighten: Double = 0.0,
    /** Mirrored left to right as the picture is shown (after the quarter turns). */
    val flipped: Boolean = false,
    /** The crop preset; without a [crop] of its own the largest area of its ratio in the middle is kept. */
    val aspect: CropAspect = CropAspect.ORIGINAL,
    /** The free-form crop; null for the whole picture or the preset's area. */
    val crop: CropRect? = null,
    /** Resizing the crop keeps its aspect (UI only). */
    val aspectLocked: Boolean = false,
    /** `adjustments.autoEnhance`: the picture's own automatic enhancement before the sliders ([AutoEnhance]). */
    val autoEnhance: Boolean = false,
    /** Values of [Adjustment]; a missing one is unchanged. */
    val adjustments: Map<Adjustment, Double> = emptyMap(),
    val filter: PhotoFilter = PhotoFilter.NONE,
    /** Tone curves, RGB and per channel (version 2). */
    val curves: ToneCurves = ToneCurves(),
    /** Hue, saturation and luminance of eight colour ranges (version 2). */
    val colorMixer: ColorMixer = ColorMixer(),
    /** Adjustments of parts of the photo, in their order (version 2, at most [MaskAdjustment.MAXIMUM]). */
    val masks: List<MaskAdjustment> = emptyList(),
    /**
     * Objects removed with the Erase tool, in order (version 2, EDIT-FORMAT §4.9): they belong to this photo, so they
     * are not part of its look ([withoutGeometry]) and a preset or Paste Edits keeps them ([withLookOf]).
     */
    val retouch: List<RetouchStroke> = emptyList(),
) {
    operator fun get(adjustment: Adjustment): Double = adjustments[adjustment] ?: adjustment.neutral

    /** The same edit with [adjustment] at [value] (clamped; the neutral value removes it). */
    fun with(adjustment: Adjustment, value: Double): PhotoEdits {
        val clamped = adjustment.clamp(value)
        return copy(
            adjustments = if (clamped == adjustment.neutral) {
                adjustments - adjustment
            } else {
                adjustments + (adjustment to clamped)
            },
        )
    }

    /** The same edit without what changes nothing: a lock alone, a crop of the whole picture, straight curves. */
    val normalized: PhotoEdits
        get() {
            val crop = crop?.takeUnless { it.isFull }
            return copy(
                aspectLocked = false,
                crop = crop,
                aspect = if (aspect == CropAspect.FREE && crop == null) CropAspect.ORIGINAL else aspect,
                adjustments = adjustments.filter { (key, value) -> value != key.neutral },
                curves = if (curves.isIdentity) ToneCurves() else curves,
                colorMixer = colorMixer.normalized,
                masks = masks.filter { !it.isIdentity }.map { it.copy(adjustments = it.edits.adjustments) },
            )
        }

    /** Changes nothing this app knows of. */
    val isIdentity: Boolean get() = normalized == PhotoEdits()

    /** The geometry (crop, turns, straighten, mirror) differs from the original. */
    val changesGeometry: Boolean
        get() = normalized.let {
            it.rotation % QUARTER_TURNS != 0 || it.straighten != 0.0 || it.flipped || it.crop != null ||
                it.aspect != CropAspect.ORIGINAL
        }

    /** Turns the picture a quarter as the user sees it; the crop turns with it (as iOS `rotate(clockwise:)`). */
    fun rotated(clockwise: Boolean): PhotoEdits {
        // The mirror is applied after the turns: on a mirrored picture a turn to the right is one to the left below.
        val step = if (clockwise != flipped) 1 else QUARTER_TURNS - 1
        return copy(
            rotation = (rotation + step) % QUARTER_TURNS,
            crop = crop?.let { if (clockwise) it.rotatedClockwise() else it.rotatedCounterclockwise() },
        )
    }

    /** Mirrors the picture left to right as the user sees it; the crop is mirrored with it. */
    fun flipped(): PhotoEdits = copy(flipped = !flipped, crop = crop?.flippedHorizontally())

    /** Only the look of this edit (colours, tones, filter): the crop, turns and mirror are reset. */
    fun withoutGeometry(): PhotoEdits = PhotoEdits(
        autoEnhance = autoEnhance,
        adjustments = adjustments,
        filter = filter,
        curves = curves,
        colorMixer = colorMixer,
        masks = masks,
    )

    /** Only the geometry of this edit. */
    fun withoutAdjustments(): PhotoEdits = copy(
        autoEnhance = false,
        adjustments = emptyMap(),
        filter = PhotoFilter.NONE,
        curves = ToneCurves(),
        colorMixer = ColorMixer(),
        masks = emptyList(),
        retouch = emptyList(),
    )

    /**
     * This edit's geometry with the look of [look] (a preset, Paste Edits): crop, turns, mirror and removed objects
     * stay.
     */
    fun withLookOf(look: PhotoEdits): PhotoEdits = look.withoutGeometry().copy(
        rotation = rotation,
        straighten = straighten,
        flipped = flipped,
        aspect = aspect,
        crop = crop,
        aspectLocked = aspectLocked,
        retouch = retouch,
    )

    /** Crop, turns, straighten and mirror back to the original; the look and the removed objects stay. */
    fun withoutGeometryChanges(): PhotoEdits = withoutGeometry().copy(retouch = retouch)

    companion object {
        const val QUARTER_TURNS = 4
        const val MAX_STRAIGHTEN = 45.0
    }
}
