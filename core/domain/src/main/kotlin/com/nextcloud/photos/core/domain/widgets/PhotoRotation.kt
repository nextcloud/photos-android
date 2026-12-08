/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.widgets

/**
 * How photos take turns in a widget (SPEC §7.22, ported from photos-apple `AmbientRotation`).
 *
 * The order is fixed for a source: in order, or shuffled with a seed that comes from the source. Time is cut into
 * slots of the widget's interval, counted from 1970, and slot n shows the photo at position n of the order, so every
 * photo comes once before any comes again, whenever the widget is drawn anew.
 */
object PhotoRotation {
    private const val FNV_OFFSET = 0xcbf29ce484222325uL
    private const val FNV_PRIME = 0x100000001b3uL

    /** A seed from a text (FNV-1a), the same in every process and on iOS. */
    fun seed(text: String): ULong {
        var hash = FNV_OFFSET
        for (byte in text.encodeToByteArray()) {
            hash = hash xor byte.toUByte().toULong()
            hash *= FNV_PRIME
        }
        return hash
    }

    /** The indices `0 until count` in an order that only depends on [seed] (Fisher–Yates with SplitMix64). */
    fun shuffledOrder(count: Int, seed: ULong): IntArray {
        val order = IntArray(count.coerceAtLeast(0)) { it }
        if (count <= 1) return order
        val generator = SplitMix64(seed)
        for (index in count - 1 downTo 1) {
            val other = (generator.next() % (index + 1).toULong()).toInt()
            val swap = order[index]
            order[index] = order[other]
            order[other] = swap
        }
        return order
    }

    /** The number of the time slot [epochMillis] is in: slots are [intervalMillis] long and counted from 1970. */
    fun slot(epochMillis: Long, intervalMillis: Long): Long =
        if (intervalMillis <= 0) 0 else Math.floorDiv(epochMillis, intervalMillis)

    /** When the slot after the one [epochMillis] is in starts: the next time the photo changes. */
    fun nextChange(epochMillis: Long, intervalMillis: Long): Long =
        (slot(epochMillis, intervalMillis) + 1) * intervalMillis

    /** The position in the order for [slot] among [count] photos. */
    fun position(slot: Long, count: Int): Int = Math.floorMod(slot, count.toLong()).toInt()

    /**
     * The order the photos of a source take turns in: [count] indices into the source's list, shuffled with [seed]
     * or in the source's order when it is null.
     */
    fun order(count: Int, seed: ULong?): IntArray =
        if (seed == null) IntArray(count.coerceAtLeast(0)) { it } else shuffledOrder(count, seed)

    /** A small, fast generator whose sequence only depends on its seed (as iOS). */
    private class SplitMix64(private var state: ULong) {
        fun next(): ULong {
            state += 0x9e3779b97f4a7c15uL
            var value = state
            value = (value xor (value shr SHIFT_1)) * 0xbf58476d1ce4e5b9uL
            value = (value xor (value shr SHIFT_2)) * 0x94d049bb133111ebuL
            return value xor (value shr SHIFT_3)
        }

        private companion object {
            const val SHIFT_1 = 30
            const val SHIFT_2 = 27
            const val SHIFT_3 = 31
        }
    }
}
