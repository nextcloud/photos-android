/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.faces

import com.nextcloud.photos.core.model.FaceBox
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * People on this device, for servers without Recognize (SPEC §7.9, ported from photos-apple `FaceClustering`, iOS
 * §22.3): the maths that groups the faces the device found.
 *
 * Each face has an embedding of its crop. Two embeddings are compared after taking away what all faces of the library
 * have in common (their mean): what is left is what this face has of its own (centered cosine). Faces join the person
 * whose centre is nearest when it is near enough; a face never joins a person who already has a face in the same
 * photo, nor one the user said it is not. People whose centres come close are merged later, unless they have different
 * names. The thresholds are iOS's, measured for Vision's feature prints; another embedding needs its own.
 */
object FaceClustering {
    /** The least centered cosine between a face and a person's centre for the face to join (iOS). */
    const val JOIN_THRESHOLD = 0.75f

    /** The least centered cosine between two people's centres to merge them (iOS). */
    const val MERGE_THRESHOLD = 0.80f

    /** The detector's face quality (0…1) below which a face is not used: dark, blurred, turned away, tiny. */
    const val MINIMUM_QUALITY = 0.25f

    /** The least width of a face in the analysed picture, in pixels. */
    const val MINIMUM_FACE_SIDE = 40.0

    /** A person is shown with faces in at least this many photos (or with a name). */
    const val MINIMUM_PHOTOS = 2

    /** The overlap from which two boxes are the same face. */
    const val SAME_FACE_OVERLAP = 0.5

    /** [vector] scaled to unit length. */
    fun normalized(vector: FloatArray): FloatArray {
        val length = sqrt(vector.fold(0f) { sum, value -> sum + value * value })
        if (length <= 0f) return vector.copyOf()
        return FloatArray(vector.size) { vector[it] / length }
    }

    /** `vector − mean`, of unit length: what a face has of its own. */
    fun centered(vector: FloatArray, mean: FloatArray): FloatArray {
        if (mean.size != vector.size) return normalized(vector)
        return normalized(FloatArray(vector.size) { vector[it] - mean[it] })
    }

    /** Dot product (the cosine of unit vectors); 0 for vectors of different length. */
    fun dot(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return 0f
        var result = 0f
        for (index in a.indices) result += a[index] * b[index]
        return result
    }

    /** Whether a face is good enough to group: clear enough and large enough in the analysed picture. */
    fun isUsable(quality: Float?, sideInPixels: Double): Boolean =
        (quality ?: 0f) >= MINIMUM_QUALITY && sideInPixels >= MINIMUM_FACE_SIDE

    /**
     * How much two face boxes overlap (intersection over union): the same face found again, on this device after a
     * change or on another device, overlaps its first box by far more than half.
     */
    fun overlap(a: FaceBox, b: FaceBox): Double {
        val left = max(a.x, b.x)
        val right = min(a.x + a.width, b.x + b.width)
        val top = max(a.y, b.y)
        val bottom = min(a.y + a.height, b.y + b.height)
        if (right <= left || bottom <= top) return 0.0
        val intersection = (right - left) * (bottom - top)
        val union = a.width * a.height + b.width * b.height - intersection
        return if (union > 0) intersection / union else 0.0
    }
}

/** The running mean of all usable face embeddings of the library (what [FaceClustering.centered] takes away). */
class FacePrintMean(sum: FloatArray = FloatArray(0), count: Int = 0) {
    var sum: FloatArray = sum
        private set
    var count: Int = count
        private set

    val mean: FloatArray get() = if (count == 0) sum.copyOf() else FloatArray(sum.size) { sum[it] / count }

    fun add(print: FloatArray) {
        if (sum.size != print.size) {
            if (sum.isNotEmpty() && count != 0) return
            sum = FloatArray(print.size)
        }
        for (index in print.indices) sum[index] += print[index]
        count++
    }
}

/** Groups faces into people, one face at a time ([FaceClustering]). */
@Suppress("TooManyFunctions") // the grouping and every change the user makes to it
class FaceClusterer(
    clusters: List<Cluster> = emptyList(),
    mean: FloatArray = FloatArray(0),
    private val joinThreshold: Float = FaceClustering.JOIN_THRESHOLD,
    private val mergeThreshold: Float = FaceClustering.MERGE_THRESHOLD,
) {
    /** A person as the grouping sees them. */
    data class Cluster(
        val id: Long,
        /** The sum of the members' normalized embeddings; the centre is `sum / count`. */
        val sum: FloatArray,
        val count: Int,
        /** The photos the person has a face in: a second face of one photo is someone else. */
        val files: Set<Long> = emptySet(),
        /** Faces the user said are not this person. */
        val rejected: Set<Long> = emptySet(),
        val name: String? = null,
    ) {
        val centre: FloatArray get() = if (count == 0) sum.copyOf() else FloatArray(sum.size) { sum[it] / count }

        override fun equals(other: Any?): Boolean = other is Cluster && id == other.id &&
            sum.contentEquals(other.sum) && count == other.count && files == other.files &&
            rejected == other.rejected && name == other.name

        override fun hashCode(): Int = id.hashCode()
    }

    /** A pair of people near enough to be one: [keep] stays (named, else larger, else older). */
    data class MergeCandidate(val keep: Long, val merge: Long, val similarity: Float)

    private val people = HashMap<Long, Cluster>()

    /** The centered centres, kept up to date as faces join. */
    private val centres = HashMap<Long, FloatArray>()

    var mean: FloatArray = mean
        private set

    val clusters: Map<Long, Cluster> get() = people

    init {
        clusters.forEach(::set)
    }

    private fun set(cluster: Cluster) {
        people[cluster.id] = cluster
        if (cluster.count >
            0
        ) {
            centres[cluster.id] = FaceClustering.centered(cluster.centre, mean)
        } else {
            centres -= cluster.id
        }
    }

    /** Takes a new mean (more faces were analysed) and centres everyone again. */
    fun recentre(mean: FloatArray) {
        this.mean = mean
        people.values.toList().forEach(::set)
    }

    /**
     * The person a face belongs to, with the similarity, or null when nobody is near enough. [print] is the face's
     * normalized embedding, [fileId] its photo (people with a face in it already are left out), [faceId] the face
     * (people it was rejected by are left out).
     */
    fun bestMatch(print: FloatArray, fileId: Long, faceId: Long? = null): Pair<Long, Float>? {
        val face = FaceClustering.centered(print, mean)
        var best: Pair<Long, Float>? = null
        val candidates = centres.filter { (id, _) ->
            val cluster = people[id]
            cluster != null && fileId !in cluster.files && (faceId == null || faceId !in cluster.rejected)
        }
        for ((id, centre) in candidates) {
            val similarity = FaceClustering.dot(face, centre)
            val current = best
            val better = current == null || similarity > current.second ||
                (similarity == current.second && id < current.first)
            if (similarity >= joinThreshold && better) best = id to similarity
        }
        return best
    }

    /** Adds a face to a person (made when [id] is new). */
    fun add(print: FloatArray, fileId: Long, to: Long) {
        val cluster = people[to] ?: Cluster(to, FloatArray(print.size), 0)
        val base = if (cluster.sum.size == print.size) cluster.sum else FloatArray(print.size)
        set(
            cluster.copy(
                sum = FloatArray(print.size) { base[it] + print[it] },
                count = cluster.count + 1,
                files = cluster.files + fileId,
            ),
        )
    }

    /** Takes a face away from a person; [rejected]: the user said it is not them, so it never joins them again. */
    fun remove(print: FloatArray, fileId: Long, faceId: Long, from: Long, rejected: Boolean) {
        var cluster = people[from] ?: return
        if (cluster.sum.size == print.size && cluster.count > 0) {
            cluster = cluster.copy(
                sum = FloatArray(print.size) { cluster.sum[it] - print[it] },
                count = cluster.count - 1,
            )
        }
        cluster = cluster.copy(
            files = cluster.files - fileId,
            rejected = if (rejected) cluster.rejected + faceId else cluster.rejected,
        )
        set(cluster)
    }

    fun rename(id: Long, name: String?) {
        people[id]?.let { people[id] = it.copy(name = name) }
    }

    /** Puts person [from] into [into]. */
    fun merge(from: Long, into: Long) {
        if (from == into) return
        val source = people[from] ?: return
        val target = people[into] ?: return
        val sum = when {
            target.sum.size == source.sum.size -> FloatArray(target.sum.size) { target.sum[it] + source.sum[it] }
            target.count == 0 -> source.sum
            else -> target.sum
        }
        people -= from
        centres -= from
        set(
            target.copy(
                sum = sum,
                count = target.count + source.count,
                files = target.files + source.files,
                rejected = target.rejected + source.rejected,
                name = target.name ?: source.name,
            ),
        )
    }

    fun delete(id: Long) {
        people -= id
        centres -= id
    }

    /**
     * Pairs of people near enough to be one, nearest first: never two with different names, nor two with faces in one
     * photo. [touched]: only pairs with one of these people (the ones that changed); null for all pairs.
     */
    fun mergeCandidates(touched: Set<Long>? = null): List<MergeCandidate> {
        val ids = centres.keys.sorted()
        val result = ids.flatMapIndexed { index, a ->
            ids.subList(index + 1, ids.size)
                .filter { b -> touched == null || a in touched || b in touched }
                .mapNotNull { b -> candidate(a, b) }
        }
        return result.sortedWith(
            compareByDescending<MergeCandidate> { it.similarity }.thenBy { it.keep }.thenBy { it.merge },
        )
    }

    /** [a] and [b] as a merge, when they are near enough and may be one. */
    @Suppress("ReturnCount") // each reason the two are not one
    private fun candidate(a: Long, b: Long): MergeCandidate? {
        val first = people[a] ?: return null
        val second = people[b] ?: return null
        val centreA = centres[a] ?: return null
        val centreB = centres[b] ?: return null
        val differentNames = first.name != null && second.name != null && first.name != second.name
        if (differentNames || first.files.any { it in second.files }) return null
        val similarity = FaceClustering.dot(centreA, centreB)
        if (similarity < mergeThreshold) return null
        val keepFirst = when {
            (first.name != null) != (second.name != null) -> first.name != null
            first.count != second.count -> first.count > second.count
            else -> a < b
        }
        return if (keepFirst) MergeCandidate(a, b, similarity) else MergeCandidate(b, a, similarity)
    }

    /**
     * Merges the people [mergeCandidates] finds, nearest first, in rounds until none are left; returns the merges done
     * (kept, merged).
     */
    fun consolidate(touched: Set<Long>? = null): List<Pair<Long, Long>> {
        val done = mutableListOf<Pair<Long, Long>>()
        var changed = touched
        repeat(MAX_ROUNDS) {
            val used = HashSet<Long>()
            val round = mutableListOf<Pair<Long, Long>>()
            for (pair in mergeCandidates(changed)) {
                if (pair.keep !in used && pair.merge !in used && stillApart(pair)) {
                    used += pair.keep
                    used += pair.merge
                    round += pair.keep to pair.merge
                }
            }
            if (round.isEmpty()) return done
            round.forEach { (kept, merged) -> merge(merged, kept) }
            done += round
            changed = round.mapTo(HashSet()) { it.first }
        }
        return done
    }

    /** Checked again: an earlier merge of this round may have changed what the two are. */
    private fun stillApart(pair: MergeCandidate): Boolean {
        val keep = people[pair.keep] ?: return false
        val other = people[pair.merge] ?: return false
        return keep.files.none { it in other.files }
    }

    private companion object {
        const val MAX_ROUNDS = 16
    }
}
