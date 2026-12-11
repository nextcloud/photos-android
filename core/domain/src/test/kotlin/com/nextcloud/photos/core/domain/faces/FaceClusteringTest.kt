/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.faces

import com.nextcloud.photos.core.model.FaceBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Synthetic face embeddings (as iOS's tests): what all faces share, what one person's faces share, and noise. */
private class SyntheticFaces(seed: Long = 42, private val dimensions: Int = 768, people: Int = 6) {
    private var state = seed
    private val common: FloatArray
    private val identities: List<FloatArray>

    init {
        common = vector()
        identities = List(people) { vector() }
    }

    /** SplitMix64, as the iOS tests. */
    private fun next(): Double {
        state += -0x61c8864680b583ebL
        var z = state
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return ((z xor (z ushr 31)) ushr 11).toDouble() / (1L shl 53).toDouble()
    }

    fun vector(): FloatArray = FaceClustering.normalized(FloatArray(dimensions) { (next() * 2 - 1).toFloat() })

    /** A face of person [index]: mostly what all faces share, some of the person, a little noise. */
    fun face(index: Int, noise: Float = 0.25f): FloatArray {
        val own = identities[index]
        val random = vector()
        return FaceClustering.normalized(FloatArray(dimensions) { common[it] + 0.6f * own[it] + noise * random[it] })
    }
}

/** On-device people's grouping (the iOS `FaceClusteringTests` cases). */
class FaceClusteringTest {
    @Test
    fun facesOfOnePersonGoTogetherAndOthersApart() {
        val faces = SyntheticFaces()
        val mean = FacePrintMean()
        val samples = mutableListOf<Triple<Int, FloatArray, Long>>()
        for (round in 0 until 8) {
            for (person in 0 until 6) {
                val print = faces.face(person)
                samples += Triple(person, print, (round * 10 + person).toLong())
                mean.add(print)
            }
        }
        val clusterer = FaceClusterer(mean = mean.mean)
        var next = 1L
        val assigned = HashMap<Int, MutableSet<Long>>()
        for ((person, print, file) in samples) {
            val id = clusterer.bestMatch(print, file)?.first ?: next
            if (id == next) next++
            clusterer.add(print, file, id)
            assigned.getOrPut(person) { HashSet() } += id
        }
        // Each person in one group, no group shared by two people.
        for (person in 0 until 6) assertEquals(1, assigned[person]?.size)
        assertEquals(6, assigned.values.flatten().toSet().size)
    }

    @Test
    fun aSecondFaceInThePhotoIsSomeoneElseAndRejectionsHold() {
        val faces = SyntheticFaces()
        val mean = FacePrintMean()
        val prints = List(4) { faces.face(0, noise = 0.15f) } + List(4) { faces.face(1, noise = 0.15f) }
        for (person in 2 until 6) mean.add(faces.face(person))
        prints.forEach(mean::add)
        val clusterer = FaceClusterer(mean = mean.mean)
        clusterer.add(prints[0], 1, 1)
        clusterer.add(prints[1], 2, 1)
        // The same person again, but in photo 1, which already has their face: not them (a mirror, a poster…).
        assertNull(clusterer.bestMatch(prints[2], 1))
        assertEquals(1L, clusterer.bestMatch(prints[2], 3)?.first)
        // The user said face 77 is not person 1.
        clusterer.remove(prints[1], fileId = 2, faceId = 77, from = 1, rejected = true)
        assertNull(clusterer.bestMatch(prints[1], 2, faceId = 77))
        assertEquals(1L, clusterer.bestMatch(prints[1], 2, faceId = 78)?.first)
        // Someone else never joins.
        assertNull(clusterer.bestMatch(prints[5], 9))
    }

    @Test
    fun peopleThatAreOneAreMergedButNamesAreNeverMixed() {
        val faces = SyntheticFaces()
        val mean = FacePrintMean()
        val anna = List(6) { faces.face(0, noise = 0.15f) }
        val ben = List(3) { faces.face(1, noise = 0.15f) }
        (anna + ben).forEach(mean::add)
        val clusterer = FaceClusterer(mean = mean.mean)
        // Anna in two groups (e.g. found before the mean settled), Ben in a third.
        anna.forEachIndexed { index, print -> clusterer.add(print, index.toLong(), if (index < 3) 1 else 2) }
        ben.forEachIndexed { index, print -> clusterer.add(print, 100L + index, 3) }
        clusterer.rename(1, "Anna")
        val merges = clusterer.consolidate()
        assertEquals(1, merges.size)
        assertEquals(1L, merges.first().first)
        assertEquals(6, clusterer.clusters[1]?.count)
        assertNull(clusterer.clusters[2])
        assertEquals(3, clusterer.clusters[3]?.count)

        // Two groups of one person with different names stay apart (the user said so).
        val named = FaceClusterer(mean = mean.mean)
        anna.forEachIndexed { index, print -> named.add(print, index.toLong(), if (index < 3) 1 else 2) }
        named.rename(1, "Anna")
        named.rename(2, "Hanna")
        assertTrue(named.consolidate().isEmpty())
        // Nor are two groups merged that have faces in one photo.
        val together = FaceClusterer(mean = mean.mean)
        anna.forEachIndexed { index, print -> together.add(print, (index % 3).toLong(), if (index < 3) 1 else 2) }
        assertTrue(together.consolidate().isEmpty())
    }

    @Test
    fun onlyChangedPeopleAreComparedAndMeansAreKept() {
        val faces = SyntheticFaces()
        val mean = FacePrintMean()
        val prints = List(4) { faces.face(2, noise = 0.15f) }
        prints.forEach(mean::add)
        // The mean is of the whole library: other people too.
        listOf(0, 1, 3, 4, 5).forEach { mean.add(faces.face(it)) }
        assertEquals(9, mean.count)
        assertEquals(768, mean.mean.size)
        val clusterer = FaceClusterer(mean = mean.mean)
        prints.forEachIndexed { index, print -> clusterer.add(print, index.toLong(), index + 1L) }
        // Nothing touched: nothing compared.
        assertTrue(clusterer.mergeCandidates(touched = emptySet()).isEmpty())
        assertFalse(clusterer.mergeCandidates(touched = setOf(1)).isEmpty())
        clusterer.consolidate(touched = setOf(1))
        assertEquals(1, clusterer.clusters.size)
    }

    @Test
    fun boxesOfTheSameFaceOverlap() {
        val box = FaceBox(0.2, 0.3, 0.1, 0.12)
        val found = FaceBox(0.205, 0.298, 0.098, 0.121)
        assertTrue(FaceClustering.overlap(box, found) > 0.85)
        assertEquals(0.0, FaceClustering.overlap(box, FaceBox(0.5, 0.3, 0.1, 0.12)), 0.0)
        assertTrue(FaceClustering.isUsable(0.5f, 80.0))
        assertFalse(FaceClustering.isUsable(0.1f, 200.0))
        assertFalse(FaceClustering.isUsable(0.9f, 20.0))
        assertFalse(FaceClustering.isUsable(null, 200.0))
    }
}
