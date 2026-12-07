/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.DeviceMediaKey
import com.nextcloud.photos.core.model.MediaStoreCursor

/** How much of a MediaStore volume a backup pass looks at (SPEC §7.18.3). */
enum class ScanMode {
    /**
     * Every file of the backed-up folders is compared with the ledger, and what waits is assigned again (folder,
     * remote path, "existing"): no cursor yet, a rebuilt media database, other choices, partial access, Android 10 and
     * older, the daily look, or asked for.
     */
    FULL,

    /** Only the files whose `GENERATION_MODIFIED` is past the cursor are read again (Android 11+). */
    INCREMENTAL,

    /** The volume's generation did not move: only files that appeared or disappeared are looked at. */
    UNCHANGED,
}

/**
 * What a pass remembers about a volume.
 *
 * @param scope [LedgerScope.signature] of the pass, with the media access
 * @param fullScanAt when the last [ScanMode.FULL] pass ended, in milliseconds
 */
data class StoredCursor(val version: String, val generation: Long?, val scope: String, val fullScanAt: Long)

/**
 * The generation cursor of SPEC §7.18.3: `MediaStore.getGeneration()` with `GENERATION_MODIFIED` on Android 11+, so a
 * pass over a large library reads only what changed; `DATE_MODIFIED` (with size, path and name) below, where every
 * pass compares.
 */
object ScanCursor {
    /** Once a day everything is compared again, as iOS. */
    const val FULL_SCAN_INTERVAL_MS: Long = 24L * 60 * 60 * 1000

    /**
     * @param partialAccess only photos the user picked are visible: picking more does not change their generation, so
     *   every pass compares everything (there are few)
     */
    @Suppress("LongParameterList")
    fun mode(
        stored: StoredCursor?,
        current: MediaStoreCursor,
        scope: String,
        partialAccess: Boolean,
        now: Long,
        force: Boolean = false,
    ): ScanMode {
        val generation = current.generation
        val storedGeneration = stored?.generation
        return when {
            force || stored == null || partialAccess -> ScanMode.FULL

            stored.version != current.version || stored.scope != scope -> ScanMode.FULL

            generation == null || storedGeneration == null -> ScanMode.FULL

            now - stored.fullScanAt >= FULL_SCAN_INTERVAL_MS || now < stored.fullScanAt -> ScanMode.FULL

            // A generation that went back is another database.
            generation < storedGeneration -> ScanMode.FULL

            generation == storedGeneration -> ScanMode.UNCHANGED

            else -> ScanMode.INCREMENTAL
        }
    }

    /**
     * Whether the file [now] has to be read again, given what the ledger [known] about it.
     *
     * @param since the generation of the last pass ([ScanMode.INCREMENTAL])
     */
    fun needsRead(mode: ScanMode, since: Long?, now: DeviceMediaKey, known: DeviceMediaKey?): Boolean {
        if (known == null) return true
        val moved = now.relativePath != known.relativePath || now.displayName != known.displayName
        if (moved || now.size != known.size || now.dateModified != known.dateModified) return true
        val generation = now.generationModified
        return mode == ScanMode.INCREMENTAL && since != null && generation != null && generation > since
    }

    /** Whether the bytes of the file changed: another size or modification time. */
    fun contentChanged(size: Long, dateModified: Long, knownSize: Long, knownDateModified: Long): Boolean =
        size != knownSize || dateModified != knownDateModified
}
