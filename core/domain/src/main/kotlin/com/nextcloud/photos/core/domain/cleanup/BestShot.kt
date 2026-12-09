/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.cleanup

import kotlin.math.abs

/**
 * The best shot of a series of similar photos, and why (SPEC §7.15, ported from iOS `BestShot`, SPEC §21.4 there).
 *
 * Each photo of a group is analysed on this device (sharpness of the picture and of its subject, exposure; faces with
 * their eyes, smile and gaze where a face detector is available). The photos are then compared *with each other*: the
 * frames of a burst are all of one scene, so what matters is which frame is sharper, whose eyes are open — not how a
 * frame compares with the rest of the library. What the user said comes first: a favourite is kept over any score.
 * Weights, thresholds and reasons are the same as on iOS, so both apps suggest the same shot.
 */
object BestShot {
    /** What the analysis of one picture found. Stored per version of the file, never uploaded. */
    data class Signals(
        val version: Int = CURRENT_VERSION,
        /** log2(1 + 1024 × Laplacian variance / tone variance) of the grey picture at [ANALYSIS_EDGE] pixels. */
        val sharpness: Float,
        /** The same for the subject (the largest face); null when there is none. */
        val subjectSharpness: Float? = null,
        /** 1: nothing clipped and the mid-tones where they belong; 0: mostly blown out or black. */
        val exposure: Float,
        val highlights: Float = 0f,
        val shadows: Float = 0f,
        /** The faces, largest first. */
        val faces: List<Face> = emptyList(),
        /** An aesthetics score, −1 … 1 (iOS: Vision's); null where none is available. */
        val aesthetics: Float? = null,
        /** A document, a receipt, a screenshot… rather than a memorable photo. */
        val isUtility: Boolean = false,
    ) {
        /** The faces large enough to judge whose eyes were found. */
        val prominentFaces: List<Face> get() = faces.filter { it.isProminent }

        /** What sharpness means for this photo: mostly its subject's, where it has one. */
        internal val detail: Float
            get() = subjectSharpness?.let { SUBJECT_SHARE * it + (1 - SUBJECT_SHARE) * sharpness } ?: sharpness
    }

    /** One face of a picture; the box is normalised (0 … 1). */
    data class Face(
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        /** 0: both eyes closed … 1: wide open; null when the eyes could not be found. */
        val eyesOpen: Float? = null,
        val isSmiling: Boolean? = null,
        /** Degrees; 0 is straight at the camera. */
        val yaw: Float? = null,
        val pitch: Float? = null,
        /** Capture quality 0 … 1, where the detector gives one. */
        val quality: Float? = null,
    ) {
        /** Large enough, and a face for sure: its eyes were found. */
        val isProminent: Boolean get() = width >= PROMINENT_WIDTH && eyesOpen != null
        val eyesClosed: Boolean get() = (eyesOpen ?: 1f) < CLOSED_EYES
        val isLooking: Boolean get() = abs(yaw ?: 0f) <= LOOKING_ANGLE && abs(pitch ?: 0f) <= LOOKING_ANGLE

        companion object {
            /** Faces narrower than this share of the picture's width are passers-by in the background. */
            const val PROMINENT_WIDTH = 0.05f

            /** Eyes below this openness are taken as closed (a blink). */
            const val CLOSED_EYES = 0.35f

            /** Turned further than this (degrees) is not looking at the camera. */
            const val LOOKING_ANGLE = 20f
        }
    }

    /** The user's culling flag (iOS ratings); Android has none yet, so every photo is [NONE]. */
    enum class Flag { NONE, PICK, REJECT }

    /** One photo of a group. */
    data class Candidate(
        val id: Long,
        val signals: Signals? = null,
        val isFavorite: Boolean = false,
        val flag: Flag = Flag.NONE,
        /** An aesthetics score used while the photo is not analysed (iOS: from "Show Similar"). */
        val quality: Float? = null,
    )

    /** Why a shot was chosen ("Sharpest, eyes open"); only what sets it apart from the others is said. */
    enum class Reason {
        FAVORITE,
        PICKED,
        EYES_OPEN,
        EVERYONE_IN_FRAME,
        SMILING,
        SHARPEST,
        LOOKING_AT_CAMERA,
        WELL_EXPOSED,
        BEST_COMPOSED,
    }

    /** The best shot of a group. */
    data class Choice(
        val best: Long,
        /** Most telling first; at most [MAXIMUM_REASONS]. Empty: the best balance of everything. */
        val reasons: List<Reason>,
        /** 0 … 1 for each analysed photo of the group (higher is better). */
        val scores: Map<Long, Float> = emptyMap(),
    ) {
        /** The group's photos from best to worst: the analysed ones by score, then the others in their order. */
        fun ranking(ids: List<Long>): List<Long> {
            val scored = ids.filter { it in scores && it != best }.sortedByDescending { scores[it] ?: 0f }
            val rest = ids.filter { it !in scores && it != best }
            return (if (best in ids) listOf(best) else emptyList()) + scored + rest
        }
    }

    const val CURRENT_VERSION = 1
    const val MAXIMUM_REASONS = 3

    /** The preview bucket analysed (pixels): sharpness needs more pixels than the 256 px grid tiles have. */
    const val ANALYSIS_BUCKET = 1024

    /** Long edge of the picture measured, in pixels. */
    const val ANALYSIS_EDGE = 768

    private const val SUBJECT_SHARE = 0.65f

    /** A frame this many doublings of Laplacian variance less detailed than the sharpest gets nothing for detail. */
    internal const val DETAIL_RANGE = 3f

    /** "Sharpest" is only said for clearly more detail than the others on average (log2 units). */
    internal const val SHARPER_BY = 0.35f
    private const val WELL_EXPOSED = 0.75f
    private const val EXPOSED_BETTER_BY = 0.2f
    private const val COMPOSED_BETTER_BY = 0.1f

    /** The best of [candidates] (in time order); null for an empty group. */
    fun choose(candidates: List<Candidate>): Choice? {
        if (candidates.isEmpty()) return null
        // What the user said first: favourites, else picks; rejected photos only when everything is rejected.
        val favorites = candidates.filter { it.isFavorite }
        val picks = candidates.filter { it.flag == Flag.PICK }
        val notRejected = candidates.filter { it.flag != Flag.REJECT }
        val lead = mutableListOf<Reason>()
        val pool = when {
            favorites.isNotEmpty() -> favorites.also { if (it.size < candidates.size) lead += Reason.FAVORITE }
            picks.isNotEmpty() -> picks.also { if (it.size < candidates.size) lead += Reason.PICKED }
            else -> notRejected.ifEmpty { candidates }
        }
        val scores = scores(candidates)
        // The highest score; on a tie the earlier shot.
        val best = pool.filter { it.id in scores }.maxWithOrNull(
            compareBy<Candidate> { scores[it.id] ?: 0f }.thenByDescending { pool.indexOf(it) },
        )
        if (best != null) {
            val reasons = lead + reasons(best, candidates.filter { it.id != best.id && it.signals != null })
            return Choice(best.id, reasons.take(MAXIMUM_REASONS), scores)
        }
        // Nothing analysed yet: the best aesthetics score, else the middle shot (often the steadiest of a burst).
        val fallback = pool.filter { it.quality != null }.maxByOrNull { it.quality ?: 0f } ?: pool[pool.size / 2]
        return Choice(fallback.id, lead, scores)
    }

    /** What each part weighs. Faces matter most where there are people: a blink spoils more than a little blur. */
    internal data class Weights(
        val detail: Float,
        val exposure: Float,
        val aesthetics: Float,
        val eyes: Float = 0f,
        val smile: Float = 0f,
        val looking: Float = 0f,
        val faceQuality: Float = 0f,
        val everyone: Float = 0f,
    ) {
        @Suppress("MagicNumber") // the weights of iOS, in one place
        companion object {
            val PEOPLE = Weights(0.22f, 0.08f, 0.12f, 0.26f, 0.1f, 0.07f, 0.07f, 0.08f)
            val SCENERY = Weights(detail = 0.45f, exposure = 0.2f, aesthetics = 0.35f)

            /** Documents, receipts, screenshots: legible beats pretty. */
            val UTILITY = Weights(detail = 0.6f, exposure = 0.3f, aesthetics = 0.1f)
        }
    }

    /** 0 … 1 for each analysed candidate, compared with the others of the group. */
    fun scores(candidates: List<Candidate>): Map<Long, Float> {
        val analysed = candidates.mapNotNull { candidate -> candidate.signals?.let { candidate.id to it } }
        if (analysed.isEmpty()) return emptyMap()
        val sharpest = analysed.maxOf { it.second.detail }
        val mostFaces = analysed.maxOf { it.second.prominentFaces.size }
        val utilityCount = analysed.count { it.second.isUtility }
        val weights = when {
            utilityCount * 2 > analysed.size -> Weights.UTILITY
            mostFaces > 0 -> Weights.PEOPLE
            else -> Weights.SCENERY
        }
        return analysed.associate { (id, signals) -> id to score(signals, weights, sharpest, mostFaces) }
    }

    private fun score(signals: Signals, weights: Weights, sharpest: Float, mostFaces: Int): Float {
        var score = weights.detail * (1 - (sharpest - signals.detail) / DETAIL_RANGE).coerceIn(0f, 1f)
        score += weights.exposure * signals.exposure.coerceIn(0f, 1f)
        score += weights.aesthetics * (((signals.aesthetics ?: 0f) + 1) / 2).coerceIn(0f, 1f)
        if (mostFaces > 0) {
            val faces = signals.prominentFaces
            val count = mostFaces.toFloat()
            score += weights.eyes * faces.count { !it.eyesClosed } / count
            score += weights.smile * faces.count { it.isSmiling == true } / count
            score += weights.looking * faces.count { it.isLooking } / count
            val qualities = faces.mapNotNull { it.quality }
            if (qualities.isNotEmpty()) {
                score += weights.faceQuality * qualities.average().toFloat() * faces.size / count
            }
            score += weights.everyone * faces.size / count
        }
        return score
    }

    /** What sets [best] apart from [others] (the analysed photos of its group), most telling first. */
    @Suppress("CyclomaticComplexMethod", "ComplexCondition") // one condition per reason, in the order of iOS
    internal fun reasons(best: Candidate, others: List<Candidate>): List<Reason> {
        val mine = best.signals ?: return emptyList()
        if (others.isEmpty()) return emptyList()
        val theirs = others.mapNotNull { it.signals }
        val reasons = mutableListOf<Reason>()
        val myFaces = mine.prominentFaces
        val hasFaces = myFaces.isNotEmpty()
        if (hasFaces && myFaces.none { it.eyesClosed } && theirs.any { s -> s.prominentFaces.any { it.eyesClosed } }) {
            reasons += Reason.EYES_OPEN
        }
        if (hasFaces && theirs.any { it.prominentFaces.size < myFaces.size } &&
            theirs.none { it.prominentFaces.size > myFaces.size }
        ) {
            reasons += Reason.EVERYONE_IN_FRAME
        }
        val mySmiles = myFaces.count { it.isSmiling == true }
        if (hasFaces && mySmiles == myFaces.size &&
            theirs.any { s -> s.prominentFaces.count { it.isSmiling == true } < mySmiles }
        ) {
            reasons += Reason.SMILING
        }
        val otherDetail = theirs.map { it.detail }
        if (mine.detail >= otherDetail.max() && mine.detail - otherDetail.average() >= SHARPER_BY) {
            reasons += Reason.SHARPEST
        }
        val myLooking = myFaces.count { it.isLooking }
        if (hasFaces && myLooking == myFaces.size &&
            theirs.any { s -> s.prominentFaces.count { it.isLooking } < myLooking }
        ) {
            reasons += Reason.LOOKING_AT_CAMERA
        }
        if (mine.exposure >= WELL_EXPOSED && theirs.any { it.exposure <= mine.exposure - EXPOSED_BETTER_BY }) {
            reasons += Reason.WELL_EXPOSED
        }
        val otherAesthetics = theirs.mapNotNull { it.aesthetics }
        val myAesthetics = mine.aesthetics
        if (myAesthetics != null && otherAesthetics.isNotEmpty() && myAesthetics >= otherAesthetics.max() &&
            myAesthetics - otherAesthetics.average() >= COMPOSED_BETTER_BY
        ) {
            reasons += Reason.BEST_COMPOSED
        }
        return reasons
    }

    private fun List<Float>.average(): Float = if (isEmpty()) 0f else sum() / size
}
