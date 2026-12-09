/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.cleanup

import java.text.Normalizer
import kotlin.math.abs

/**
 * "Similar shots" of Clean up (SPEC §7.15, ported from iOS `SimilarShots`): series of shots of one scene across the
 * whole library (a burst, a retake, a dozen tries at one sunset), the best shot of each, and what deleting the others
 * frees.
 *
 * Photos in time order, each compared with the one before: taken at most [SERIES_GAP_SECONDS] later (as iOS
 * `Similarity.seriesGap`) and alike by their perceptual hashes ([PerceptualHash.isAlike], where iOS compares Vision
 * feature prints). So the whole library is one pass.
 *
 * Conservative like the rest of Clean up: copies of one shot are never offered against each other. A HEIC and the
 * JPEG beside it, or the same file in two folders (same size and capture second: those are for Duplicates), are one
 * shot; the shot that is kept keeps all its copies.
 */
object SimilarShots {
    /** Photos further apart than this (seconds) are not one series, however alike (iOS: 10 minutes). */
    const val SERIES_GAP_SECONDS = 10L * 60

    /** Copies of one shot in another format are taken at most this far apart (seconds; iOS `CopyStacks.maximumGap`). */
    const val COPY_GAP_SECONDS = 2L

    /** One hashed photo, as the grouping needs it. */
    data class Photo(
        val id: Long,
        /** Capture time, seconds since 1970. */
        val date: Long,
        val hash: ShotHash,
        val isFavorite: Boolean = false,
        val size: Long,
        val name: String,
        val directory: String,
        val canDelete: Boolean = true,
        /** What the best-shot analysis found; null while the photo is not analysed. */
        val signals: BestShot.Signals? = null,
        val quality: Float? = null,
    )

    /** A series of two or more shots, with the one suggested to keep. */
    data class Group(
        /** Every file of the series, in time order. */
        val ids: List<Long>,
        /** The shots: the files of each, in time order. Two or more. */
        val shots: List<List<Long>>,
        /** The file shown for the best shot. */
        val best: Long,
        /** The files of the best shot (it and its copies): never offered for deletion. */
        val kept: List<Long>,
        /** The files of the other shots the user may delete, in time order. */
        val others: List<Long>,
        /** What deleting [others] frees, in bytes. */
        val bytes: Long,
        /** Why the best shot was chosen. */
        val reasons: List<BestShot.Reason> = emptyList(),
        /** The shots analysed for the best shot; fewer than [shots] means the choice may still change. */
        val analysed: Int = 0,
    ) {
        val id: Long get() = ids.firstOrNull() ?: best
    }

    /** Cuts photos, fed in time order, into series. */
    class Builder(
        private val alike: (ShotHash, ShotHash) -> Boolean = PerceptualHash::isAlike,
        private val gap: Long = SERIES_GAP_SECONDS,
    ) {
        private var current = mutableListOf<MutableList<Photo>>()
        private var last: Photo? = null
        private val groups = mutableListOf<Group>()

        /** Adds the next photo. Photos must come in order of (date, id); one out of order starts a new series. */
        fun add(photo: Photo) {
            val previous = last
            when {
                previous == null || photo.date < previous.date || photo.date - previous.date > gap -> {
                    close()
                    current = mutableListOf(mutableListOf(photo))
                }

                isCopy(photo, previous) -> current.last().add(photo)

                alike(previous.hash, photo.hash) -> current.add(mutableListOf(photo))

                else -> {
                    close()
                    current = mutableListOf(mutableListOf(photo))
                }
            }
            last = photo
        }

        /** Ends the last series and returns every series, newest first (and starts over). */
        fun finish(): List<Group> {
            close()
            last = null
            return groups.reversed().also { groups.clear() }
        }

        private fun close() {
            if (current.size >= 2) group(current)?.let { groups += it }
            current = mutableListOf()
        }
    }

    /** All series among [photos] (any order), newest first. */
    fun groups(
        photos: List<Photo>,
        alike: (ShotHash, ShotHash) -> Boolean = PerceptualHash::isAlike,
        gap: Long = SERIES_GAP_SECONDS,
    ): List<Group> {
        val builder = Builder(alike, gap)
        photos.sortedWith(compareBy<Photo> { it.date }.thenBy { it.id }).forEach(builder::add)
        return builder.finish()
    }

    /** Two files of one shot: a copy in another format beside it, or the same file elsewhere (size, capture second). */
    internal fun isCopy(photo: Photo, other: Photo): Boolean {
        if (photo.size > 0 && photo.size == other.size && photo.date == other.date) return true
        return photo.directory == other.directory && abs(photo.date - other.date) <= COPY_GAP_SECONDS &&
            baseName(photo.name) == baseName(other.name)
    }

    /** The name without its extension, normalised and in lower case (iOS `CopyStacks.baseName`). */
    internal fun baseName(name: String): String =
        Normalizer.normalize(name.substringBeforeLast('.'), Normalizer.Form.NFC).lowercase()

    /**
     * The group of some shots: the best shot ([BestShot.choose]), a shot counting as favourite when any of its files
     * is one, and analysed as the file it shows. Null when the user may delete none of the other shots.
     */
    internal fun group(shots: List<List<Photo>>): Group? {
        val candidates = shots.map { files ->
            BestShot.Candidate(
                id = files.first().id,
                signals = files.firstNotNullOfOrNull { it.signals },
                isFavorite = files.any { it.isFavorite },
                quality = files.mapNotNull { it.quality }.maxOrNull(),
            )
        }
        val choice = BestShot.choose(candidates) ?: return null
        val bestShot = shots.first { it.first().id == choice.best }
        val others = shots.filter { it.first().id != choice.best }.flatten().filter { it.canDelete }
        if (others.isEmpty()) return null
        // The best shot's own file shown: a favourite file, else the analysed one, else the best rated, else the first.
        val shown = bestShot.firstOrNull { it.isFavorite }?.id
            ?: bestShot.firstOrNull { it.signals != null }?.id
            ?: bestShot.maxByOrNull { it.quality ?: -1f }?.id
            ?: choice.best
        return Group(
            ids = shots.flatten().map { it.id },
            shots = shots.map { shot -> shot.map { it.id } },
            best = shown,
            kept = bestShot.map { it.id },
            others = others.map { it.id },
            bytes = others.sumOf { it.size },
            reasons = choice.reasons,
            analysed = candidates.count { it.signals != null },
        )
    }
}
