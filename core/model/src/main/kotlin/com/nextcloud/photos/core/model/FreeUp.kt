/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import kotlinx.serialization.Serializable

/** How long new photos and videos stay on the device whatever the backup says (SPEC §7.18.8, as iOS §22.1). */
@Serializable
enum class FreeUpKeepPeriod {
    NONE,
    WEEK,
    MONTH,
    THREE_MONTHS,
    SIX_MONTHS,
    YEAR,
}

/**
 * What the user keeps on this device when freeing up space (SPEC §7.18.8): a preference of the device, not of an
 * account, as iOS `backup.freeUpOptions`. Unknown fields are ignored when reading.
 *
 * @param keepRecent photos and videos taken in this period stay (default the last 30 days)
 * @param keepFavorites favourites (MediaStore `IS_FAVORITE`, Android 11+) stay (default on)
 */
@Serializable
data class FreeUpOptions(val keepRecent: FreeUpKeepPeriod = FreeUpKeepPeriod.MONTH, val keepFavorites: Boolean = true)

/**
 * Why a backed-up photo stays on the device, in the order the rules are applied: each photo is counted once, for the
 * first reason that holds (as iOS `FreeUpKeepReason`).
 */
enum class FreeUpKeepReason {
    /** A favourite, and the user keeps favourites. */
    FAVORITE,

    /** Taken in the period the user keeps (a photo without a date counts as recent). */
    RECENT,

    /** The file on the device is not the one that was backed up: its size or modification time changed since. */
    CHANGED,

    /** The ledger does not have it as uploaded or found on the server with a server path. */
    INCOMPLETE,

    /** The server does not list it right now with the device's size, the recorded file id or a matching checksum. */
    NOT_VERIFIED,
}

/** A count of photos and videos and their size on the device. */
data class FreeUpTally(val count: Int = 0, val bytes: Long = 0) {
    operator fun plus(bytes: Long) = FreeUpTally(count + 1, this.bytes + bytes)
}

/**
 * A photo or video that may be removed from this device: its file is on the server with the same size.
 *
 * @param item its ledger row as the check read it
 * @param bytes what removing it frees (MediaStore's `SIZE` now)
 * @param takenAt capture time (epoch milliseconds), null when unknown
 */
data class FreeUpCandidate(val item: BackupLedgerItem, val bytes: Long, val takenAt: Long?) {
    val mediaStoreId: Long get() = requireNotNull(item.mediaStoreId)
}

/** What a check found: the photos that may be removed (newest first) and those that stay, by reason. */
data class FreeUpPlan(
    val candidates: List<FreeUpCandidate> = emptyList(),
    val kept: Map<FreeUpKeepReason, FreeUpTally> = emptyMap(),
) {
    val bytes: Long get() = candidates.sumOf { it.bytes }

    val keptCount: Int get() = kept.values.sumOf { it.count }
}

/** How far a check has come. */
sealed interface FreeUpProgress {
    /** Listing the server's folders. */
    data class Listing(val done: Int, val total: Int) : FreeUpProgress

    /** Comparing the device's files with the server's checksums. */
    data class Hashing(val done: Int, val total: Int) : FreeUpProgress
}

/**
 * A quick estimate of what freeing up would offer, from the ledger and MediaStore without asking the server (the backup
 * screen). The free-up screen checks with the server before it offers anything.
 */
data class FreeUpEstimate(val count: Int = 0, val bytes: Long = 0) {
    /** Worth a card on the backup screen (as iOS: at least 100 MB). */
    val worthOffering: Boolean get() = count > 0 && bytes >= OFFER_THRESHOLD

    companion object {
        const val OFFER_THRESHOLD = 100_000_000L
    }
}
