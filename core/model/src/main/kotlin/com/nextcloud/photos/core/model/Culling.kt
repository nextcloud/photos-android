/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

/** Pick, reject or neither: the flag of a photo while culling (SPEC §7.8 ratings, as iOS §15.2 `CullingFlag`). */
enum class CullingFlag { NONE, PICK, REJECT }

/**
 * The rating and flag of one photo (as iOS `CullingMark`). Kept on the server as collaborative system tags
 * ([CullingTags]), so every device and the web see the same.
 *
 * @param rating 0 (unrated) to 5 stars; values outside are clamped
 */
class CullingMark(rating: Int = 0, val flag: CullingFlag = CullingFlag.NONE) {
    val rating: Int = rating.coerceIn(0, CullingTags.MAX_RATING)

    val isEmpty: Boolean get() = rating == 0 && flag == CullingFlag.NONE

    fun copy(rating: Int = this.rating, flag: CullingFlag = this.flag) = CullingMark(rating, flag)

    override fun equals(other: Any?): Boolean = other is CullingMark && other.rating == rating && other.flag == flag

    override fun hashCode(): Int = rating * FLAG_FACTOR + flag.ordinal

    override fun toString(): String = "CullingMark(rating=$rating, flag=$flag)"

    companion object {
        val NONE = CullingMark()
        private const val FLAG_FACTOR = 31
    }
}

/**
 * The system tags that hold ratings and flags (as iOS `CullingTags`). The names are the same on every device and in
 * every language (the server knows nothing else of them); the app shows them in the user's language.
 */
object CullingTags {
    const val MAX_RATING = 5

    /** "Pick" and "Rejected", as Lightroom calls the two flags. */
    const val PICK = "Pick"
    const val REJECTED = "Rejected"
    private const val STAR = '★'

    /** What a tag stands for. */
    sealed interface Meaning {
        data class Rating(val stars: Int) : Meaning

        data class Flag(val flag: CullingFlag) : Meaning
    }

    /** "★", "★★" … "★★★★★". */
    fun ratingName(stars: Int): String = STAR.toString().repeat(stars.coerceIn(1, MAX_RATING))

    val ratingNames: List<String> = (1..MAX_RATING).map(::ratingName)

    /** Every name the app reads and writes. */
    val allNames: List<String> = ratingNames + listOf(PICK, REJECTED)

    /**
     * The meaning of a tag, null for any other tag. "pick" and "PICK" count as "Pick": an existing tag of that name
     * (another case) is reused when the server creates them.
     */
    fun meaning(name: String): Meaning? {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty() && trimmed.length <= MAX_RATING && trimmed.all { it == STAR }) {
            return Meaning.Rating(trimmed.length)
        }
        return when {
            trimmed.equals(PICK, ignoreCase = true) -> Meaning.Flag(CullingFlag.PICK)
            trimmed.equals(REJECTED, ignoreCase = true) -> Meaning.Flag(CullingFlag.REJECT)
            else -> null
        }
    }

    /** The tag name of a meaning (no flag has none). */
    fun name(meaning: Meaning): String? = when (meaning) {
        is Meaning.Rating -> if (meaning.stars > 0) ratingName(meaning.stars) else null

        is Meaning.Flag -> when (meaning.flag) {
            CullingFlag.PICK -> PICK
            CullingFlag.REJECT -> REJECTED
            CullingFlag.NONE -> null
        }
    }

    /**
     * The mark that the tags of a file make. Several ratings (set on two devices at once): the highest counts. Pick
     * and Rejected together: Pick counts, so "Delete rejected" never deletes a photo someone picked.
     */
    fun mark(names: Iterable<String>): CullingMark {
        var rating = 0
        var picked = false
        var rejected = false
        for (name in names) {
            when (val meaning = meaning(name)) {
                is Meaning.Rating -> rating = maxOf(rating, meaning.stars)

                is Meaning.Flag -> when (meaning.flag) {
                    CullingFlag.PICK -> picked = true
                    CullingFlag.REJECT -> rejected = true
                    CullingFlag.NONE -> Unit
                }

                null -> Unit
            }
        }
        val flag = when {
            picked -> CullingFlag.PICK
            rejected -> CullingFlag.REJECT
            else -> CullingFlag.NONE
        }
        return CullingMark(rating, flag)
    }

    /** The tag meanings that make up a mark. */
    fun meanings(mark: CullingMark): Set<Meaning> = buildSet {
        if (mark.rating > 0) add(Meaning.Rating(mark.rating))
        if (mark.flag != CullingFlag.NONE) add(Meaning.Flag(mark.flag))
    }

    /** What has to change on a file: the names to remove (as the server has them) and the meanings to add. */
    data class Change(val remove: Set<String>, val add: Set<Meaning>) {
        val isEmpty: Boolean get() = remove.isEmpty() && add.isEmpty()
    }

    /**
     * What has to change on a file whose culling tags are [current] (names as the server has them) so that it carries
     * [target]. Only what differs changes; a duplicate of a wanted tag (another case) is removed, one copy stays.
     */
    fun changes(current: Iterable<String>, target: CullingMark): Change {
        val wanted = meanings(target)
        val remove = mutableSetOf<String>()
        val present = mutableSetOf<Meaning>()
        for (name in current) {
            val meaning = meaning(name) ?: continue
            if (meaning in wanted && meaning !in present) present += meaning else remove += name
        }
        return Change(remove, wanted - present)
    }
}

/** A culling key or menu command (as iOS `CullingCommand`). */
sealed interface CullingCommand {
    /** 0 clears the rating. */
    data class Rate(val stars: Int) : CullingCommand

    data class Flag(val flag: CullingFlag) : CullingCommand

    /** The mark after this command; the part it does not touch stays. */
    fun applied(mark: CullingMark): CullingMark = when (this) {
        is Rate -> mark.copy(rating = stars.coerceIn(0, CullingTags.MAX_RATING))
        is Flag -> mark.copy(flag = flag)
    }

    companion object {
        /** The keys photographers know from Lightroom and Photo Mechanic: P pick, X reject, U unflag, 1–5, 0 none. */
        fun ofKey(key: Char): CullingCommand? = when (key) {
            'p', 'P' -> Flag(CullingFlag.PICK)
            'x', 'X' -> Flag(CullingFlag.REJECT)
            'u', 'U' -> Flag(CullingFlag.NONE)
            in '0'..'5' -> Rate(key - '0')
            else -> null
        }

        /** The keys [ofKey] understands, lower case. */
        val KEYS: List<Char> = listOf('p', 'x', 'u', '0', '1', '2', '3', '4', '5')
    }
}

/** Which photos a grid shows while culling (as iOS `CullingFilter`). */
sealed interface CullingFilter {
    /** Whether a photo with this mark is shown. */
    fun matches(mark: CullingMark): Boolean

    data object All : CullingFilter {
        override fun matches(mark: CullingMark) = true
    }

    data object Picks : CullingFilter {
        override fun matches(mark: CullingMark) = mark.flag == CullingFlag.PICK
    }

    data object Rejected : CullingFilter {
        override fun matches(mark: CullingMark) = mark.flag == CullingFlag.REJECT
    }

    /** Neither picked nor rejected: what is still to be looked at. */
    data object Unflagged : CullingFilter {
        override fun matches(mark: CullingMark) = mark.flag == CullingFlag.NONE
    }

    /** Everything but the rejected ones. */
    data object NotRejected : CullingFilter {
        override fun matches(mark: CullingMark) = mark.flag != CullingFlag.REJECT
    }

    /** At least this many stars (1–5). */
    data class Rating(val atLeast: Int) : CullingFilter {
        override fun matches(mark: CullingMark) = mark.rating >= atLeast
    }

    data object Unrated : CullingFilter {
        override fun matches(mark: CullingMark) = mark.rating == 0
    }
}
