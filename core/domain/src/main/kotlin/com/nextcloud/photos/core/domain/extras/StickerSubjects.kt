/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.extras

import com.nextcloud.photos.core.model.ArchivePaths
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind

/** One subject the on-device segmentation found in a photo (a person, a pet, an object in front). */
data class StickerSubject(
    /** Its number in the segmentation result. */
    val instance: Int,
    /** Its bounding box in the picture's unit coordinates (origin top left). */
    val box: CollageRect,
    /** The share of the picture's pixels it covers (0…1). */
    val coverage: Double,
)

/**
 * Which subjects become the sticker, and which photos make a person's sticker pack (SPEC §8, ported from photos-apple
 * `StickerSubjects`, §15.8.2). The segmentation itself is the device's (ML Kit in the Google Play build).
 */
object StickerSubjects {
    /** Subjects smaller than this share of the picture are specks in the background, not what the photo is of. */
    const val MINIMUM_COVERAGE = 0.01

    /** How many stickers a person's pack has at most. */
    const val PACK_SIZE = 8

    /** A face smaller than this (share of the picture's width) gives a sticker of a crowd, not of the person. */
    const val MINIMUM_FACE_WIDTH = 0.06

    /**
     * The subjects to lift. With a [face] (a person's sticker): the subject that contains the face's centre, else the
     * one that overlaps the face most; none when no subject touches it. Without: every subject that is not a speck,
     * lifted together; the largest when all are small.
     */
    fun choose(subjects: List<StickerSubject>, face: CollageRect? = null): List<Int> = when {
        subjects.isEmpty() -> emptyList()

        face != null -> listOfNotNull(holder(subjects, face))

        else -> subjects.filter { it.coverage >= MINIMUM_COVERAGE }.map { it.instance }.sorted()
            .ifEmpty { listOfNotNull(subjects.maxByOrNull { it.coverage }?.instance) }
    }

    /** The subject that holds the face's centre, else the one that overlaps the face most. */
    private fun holder(subjects: List<StickerSubject>, face: CollageRect): Int? =
        subjects.filter { it.box.contains(face.midX, face.midY) }.maxByOrNull { it.coverage }?.instance
            ?: subjects.map { it to area(it.box.intersection(face)) }.filter { it.second > 0 }
                .maxByOrNull { it.second }?.first?.instance

    private fun area(rect: CollageRect) = if (rect.isEmpty) 0.0 else rect.width * rect.height

    private fun CollageRect.contains(px: Double, py: Double) = px >= x && px <= maxX && py >= y && py <= maxY

    /**
     * The photos for a person's sticker pack: those where the face ([faces], unit coordinates) is large enough,
     * favourites first (up to half), the rest spread over time; at most [count] file ids, largest faces first.
     */
    fun packPhotos(items: List<MediaItem>, faces: Map<Long, CollageRect>, count: Int = PACK_SIZE): List<Long> {
        val usable = items
            .filter { it.kind == MediaKind.IMAGE && !it.isLivePhotoVideo && !ArchivePaths.isArchived(it.path) }
            .filter { (faces[it.fileId]?.width ?: 0.0) >= MINIMUM_FACE_WIDTH }
            .sortedBy { it.captureTime }
        if (count <= 0 || usable.isEmpty()) return emptyList()
        val favorites = usable.filter { it.favorite }
        val fromFavorites = CollagePicker.spread(favorites, minOf(favorites.size, count / 2))
        val taken = fromFavorites.mapTo(HashSet()) { it.fileId }
        val chosen =
            fromFavorites + CollagePicker.spread(usable.filterNot { it.fileId in taken }, count - fromFavorites.size)
        // Larger faces first: they make the clearest stickers.
        return chosen.sortedByDescending { faces[it.fileId]?.width ?: 0.0 }.map { it.fileId }
    }
}
