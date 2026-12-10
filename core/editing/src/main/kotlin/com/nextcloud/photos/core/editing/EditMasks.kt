/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.editing

import android.graphics.Bitmap
import androidx.core.graphics.scale
import com.nextcloud.photos.core.domain.editing.MaskAdjustment
import com.nextcloud.photos.core.domain.editing.MaskField
import com.nextcloud.photos.core.domain.editing.MaskTarget
import com.nextcloud.photos.core.domain.editing.MaskUpsampling
import com.nextcloud.photos.core.domain.editing.SkyMask
import com.nextcloud.photos.core.logging.PhotosLog
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Finds the subject or the people of a picture (docs/EDIT-FORMAT.md §4.6): ML Kit in the Google Play builds, nothing
 * in the F-Droid ones (no Google libraries there). Called off the main thread; may block.
 */
interface MaskSegmenter {
    /** The segmentations this device has: [MaskTarget.SUBJECT] and/or [MaskTarget.PEOPLE]. */
    val targets: Set<MaskTarget>

    /** The mask of [target] on [picture] (its size or smaller, same aspect). */
    fun segment(target: MaskTarget, picture: Bitmap): Segmentation

    /** [objects] finds anything on this device (the Erase tool picks objects by a tap). */
    val picksObjects: Boolean get() = false

    /**
     * The objects of [picture] one by one (people, pets, things in front), each as a mask of [picture]'s size, for
     * the Erase tool (as iOS's foreground and person instances); empty when there is none or this device cannot look.
     */
    fun objects(picture: Bitmap): List<PictureObject> = emptyList()

    /** No segmentation (F-Droid): the sky is still found, by [SkyMask]. */
    object None : MaskSegmenter {
        override val targets: Set<MaskTarget> = emptySet()

        override fun segment(target: MaskTarget, picture: Bitmap): Segmentation = Segmentation.Unavailable
    }
}

/**
 * One object of a picture ([MaskSegmenter.objects]): [mask] is [width] × [height] coverage (0 … 255, rows from the
 * top), [person] when it is a person.
 */
class PictureObject(val mask: ByteArray, val width: Int, val height: Int, val person: Boolean) {
    /** The share of the picture it covers at least half. */
    val share: Double get() = mask.count { (it.toInt() and BYTE) >= HALF }.toDouble() / maxOf(1, width * height)

    /** How much of the [radius] pixels around ([x], [y]) (pixels of the picture) it covers at least half. */
    fun coverage(x: Int, y: Int, radius: Int): Int {
        var count = 0
        for (dy in -radius..radius) {
            for (dx in -radius..radius) {
                val px = x + dx
                val py = y + dy
                if (px in 0 until width && py in 0 until height &&
                    (mask[py * width + px].toInt() and BYTE) >= HALF
                ) {
                    count++
                }
            }
        }
        return count
    }

    private companion object {
        const val BYTE = 0xFF
        const val HALF = 128
    }
}

/** What a segmentation found. */
sealed interface Segmentation {
    /** The part, 0 … 1. */
    data class Found(val field: MaskField) : Segmentation

    /** The picture has no such part (no person, no sky). */
    data object NotFound : Segmentation

    /** The device cannot look for it (no segmentation here, the model is not downloaded yet). */
    data object Unavailable : Segmentation
}

/**
 * The masks of edits (SPEC §7.16, docs/EDIT-FORMAT.md §4.6, as iOS `EditMasks`): found on the device each time a photo
 * is rendered, on the picture before any edit, on a copy with a long edge of 768 px (sky: 192 px), then scaled up
 * along the picture's own edges ([MaskUpsampling]). Masks found already are kept by picture (a fingerprint of it), so
 * moving a slider or drawing tiles does not segment again.
 */
object EditMasks {
    /** Long edge of the picture masks are found on (EDIT-FORMAT §4.6). */
    const val WORK_PIXELS = 768

    /**
     * Long edge up to which a mask is scaled along the picture's edges; larger pictures (the original, when saved)
     * read it bilinearly from there.
     */
    const val DETAIL_PIXELS = 2048
    private const val CACHE_SIZE = 24
    private const val FINGERPRINT = 8
    private const val FINGERPRINT_BYTES = 8
    private const val TAG = "EditMasks"
    private const val BYTE = 0xFF
    private const val ALPHA_SHIFT = 24
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8

    /**
     * The device's segmentation; the app sets it when it starts (Google Play builds: ML Kit). Another one forgets the
     * masks found so far.
     */
    @Volatile
    var segmenter: MaskSegmenter = MaskSegmenter.None
        set(value) {
            field = value
            synchronized(cache) { cache.clear() }
        }

    /** The kinds of masks this device finds: the sky always, the others where [segmenter] has them. */
    val targets: Set<MaskTarget>
        get() = buildSet {
            val segmentations = segmenter.targets
            if (MaskTarget.SUBJECT in segmentations) {
                add(MaskTarget.SUBJECT)
                add(MaskTarget.BACKGROUND)
            }
            add(MaskTarget.SKY)
            if (MaskTarget.PEOPLE in segmentations) add(MaskTarget.PEOPLE)
        }

    /** Found segmentations at work size, by target and picture (as iOS's cache of 24). */
    private val cache = object : LinkedHashMap<String, Segmentation>(CACHE_SIZE, 1f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Segmentation>?) = size > CACHE_SIZE
    }

    /** What [mask] covers on [source] (the picture before any edit). */
    sealed interface Lookup {
        /** Covers [field] (scaled to the picture, inverted already where the mask says so). */
        data class Covers(val field: MaskField) : Lookup

        /** The picture has no such part: the mask changes nothing. */
        data object NotFound : Lookup

        /** This device cannot find it: the mask changes nothing. */
        data object Unavailable : Lookup
    }

    /** The coverage of [mask] on [source], or null when it changes nothing (EDIT-FORMAT §4.6). */
    fun field(mask: MaskAdjustment, source: Bitmap): MaskField? = (find(mask, source) as? Lookup.Covers)?.field

    /**
     * What [mask] covers on [source], at the picture's size up to [DETAIL_PIXELS] on the long edge. A background
     * without a subject is the whole picture (as iOS).
     */
    fun find(mask: MaskAdjustment, source: Bitmap): Lookup {
        val invert = mask.invertsSegmentation
        return when (val found = segmentation(mask.target.segmentation, source)) {
            Segmentation.Unavailable -> Lookup.Unavailable

            Segmentation.NotFound -> if (invert) Lookup.Covers(MaskField.EVERYWHERE) else Lookup.NotFound

            is Segmentation.Found -> {
                val field = upsample(found.field, source)
                Lookup.Covers(if (invert) field.inverted() else field)
            }
        }
    }

    /** The segmentation of [target] on [source] at work size: from the cache or found now. */
    fun segmentation(target: MaskTarget, source: Bitmap): Segmentation {
        val key = "${target.key}-${fingerprint(source)}"
        synchronized(cache) { cache[key] }?.let { return it }
        val found = try {
            segment(target, source)
        } catch (@Suppress("TooGenericExceptionCaught") e: RuntimeException) {
            PhotosLog.w(TAG, "Segmentation of ${target.key} failed", e)
            Segmentation.Unavailable
        }
        // A segmentation that may work later (a model being downloaded) is not kept.
        if (found != Segmentation.Unavailable) synchronized(cache) { cache[key] = found }
        return found
    }

    private fun segment(target: MaskTarget, source: Bitmap): Segmentation {
        val picture = software(source)
        return when (target) {
            MaskTarget.SKY -> {
                val small = scaled(picture, SkyMask.WORK_PIXELS)
                SkyMask.find(pixelsOf(small), small.width, small.height)
                    ?.let(Segmentation::Found) ?: Segmentation.NotFound
            }

            MaskTarget.BACKGROUND -> segment(MaskTarget.SUBJECT, picture)

            else -> if (target in segmenter.targets) {
                segmenter.segment(target, scaled(picture, WORK_PIXELS))
            } else {
                Segmentation.Unavailable
            }
        }
    }

    /** [small] scaled up along the edges of [source], to its size up to [DETAIL_PIXELS]. */
    private fun upsample(small: MaskField, source: Bitmap): MaskField {
        if (small.width == 1 && small.height == 1) return small
        val picture = scaled(software(source), DETAIL_PIXELS)
        if (picture.width == small.width && picture.height == small.height) return small
        val guide = Bitmap.createScaledBitmap(picture, small.width, small.height, true)
        return MaskUpsampling.upsample(
            small,
            MaskUpsampling.lumas(pixelsOf(guide)),
            pixelsOf(picture),
            picture.width,
            picture.height,
        )
    }

    /**
     * A short fingerprint of a picture (as iOS): its size and an 8 × 8 copy. The same photo gives the same key in
     * every render, another photo a different one.
     */
    private fun fingerprint(picture: Bitmap): String {
        val thumbnail = Bitmap.createScaledBitmap(software(picture), FINGERPRINT, FINGERPRINT, true)
        val digest = MessageDigest.getInstance("SHA-256")
        pixelsOf(thumbnail).forEach { pixel ->
            digest.update((pixel shr RED_SHIFT).toByte())
            digest.update((pixel shr GREEN_SHIFT).toByte())
            digest.update(pixel.toByte())
        }
        digest.update("${picture.width}x${picture.height}".toByteArray())
        return digest.digest().take(FINGERPRINT_BYTES).joinToString("") { "%02x".format(it) }
    }

    /** [field] as a grey bitmap (red, green and blue the coverage), as the mask shader reads it. */
    fun bitmap(field: MaskField): Bitmap {
        val pixels = IntArray(field.width * field.height) { index ->
            val value = field.values[index].toInt() and BYTE
            (BYTE shl ALPHA_SHIFT) or (value shl RED_SHIFT) or (value shl GREEN_SHIFT) or value
        }
        return Bitmap.createBitmap(pixels, field.width, field.height, Bitmap.Config.ARGB_8888)
    }

    /** A grey [bitmap] (red the coverage) as a mask. */
    fun field(bitmap: Bitmap): MaskField {
        val pixels = pixelsOf(software(bitmap))
        return MaskField(ByteArray(pixels.size) { (pixels[it] shr RED_SHIFT).toByte() }, bitmap.width, bitmap.height)
    }

    /** [picture] with a long edge of at most [longEdge]. */
    private fun scaled(picture: Bitmap, longEdge: Int): Bitmap {
        val longest = max(picture.width, picture.height)
        if (longest <= longEdge) return picture
        val factor = longEdge.toDouble() / longest
        return picture.scale(
            max(1, (picture.width * factor).roundToInt()),
            max(1, (picture.height * factor).roundToInt()),
        )
    }

    private fun pixelsOf(bitmap: Bitmap): IntArray = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    private fun software(bitmap: Bitmap): Bitmap =
        if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
}
