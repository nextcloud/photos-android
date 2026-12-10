/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.slideshow

/**
 * The order of a slideshow that runs for hours (the TV's family slideshow and screensaver, SPEC §9, ported from
 * photos-apple `FamilySlideshow`): every photo once in a shuffled order before any comes again, the same order for the
 * same seed (so it goes on where it stopped after a restart), and never the same photo twice in a row across rounds.
 */
object FamilySlideshow {
    private const val GOLDEN = 0x9E3779B97F4A7C15uL

    /** The order of one [round] of [ids]. */
    fun round(ids: List<Long>, seed: ULong, round: Int): List<Long> {
        val order = shuffled(ids, seed, round).toMutableList()
        // Two photos simply take turns; with more, the first of a round is not the last of the previous one. Only the
        // first two change places, so the last of a round is always that of its shuffle.
        if (order.size > 2 && round > 0 && order.first() == shuffled(ids, seed, round - 1).last()) {
            order[0] = order[1].also { order[1] = order[0] }
        }
        return order
    }

    /** The photo at [position] counted from the start of the slideshow. */
    fun photo(ids: List<Long>, seed: ULong, position: Long): Long? {
        val count = ids.distinct().size
        if (count == 0 || position < 0) return null
        return round(ids, seed, (position / count).toInt())[(position % count).toInt()]
    }

    internal fun shuffled(ids: List<Long>, seed: ULong, round: Int): List<Long> {
        val order = ids.distinct().sorted().toMutableList()
        if (order.size <= 2) return order
        val generator = SplitMix64(seed + round.toULong() * GOLDEN)
        // Fisher–Yates from the front (the order is per device; it is not shared with iOS).
        for (index in 0 until order.size - 1) {
            val other = index + generator.nextBelow((order.size - index).toULong()).toInt()
            order[index] = order[other].also { order[other] = order[index] }
        }
        return order
    }

    /** SplitMix64 (as photos-apple's): a small, fast generator whose sequence only depends on its seed. */
    internal class SplitMix64(private var state: ULong) {
        fun next(): ULong {
            state += GOLDEN
            var z = state
            z = (z xor (z shr SHIFT_1)) * 0xBF58476D1CE4E5B9uL
            z = (z xor (z shr SHIFT_2)) * 0x94D049BB133111EBuL
            return z xor (z shr SHIFT_3)
        }

        /** A number below [bound] without modulo bias (rejection sampling). */
        fun nextBelow(bound: ULong): ULong {
            val limit = ULong.MAX_VALUE - ULong.MAX_VALUE % bound
            var value = next()
            while (value >= limit) value = next()
            return value % bound
        }

        private companion object {
            const val SHIFT_1 = 30
            const val SHIFT_2 = 27
            const val SHIFT_3 = 31
        }
    }
}
