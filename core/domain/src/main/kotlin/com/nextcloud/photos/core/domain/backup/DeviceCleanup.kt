/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.DeviceMedia
import com.nextcloud.photos.core.model.FreeUpKeepPeriod
import com.nextcloud.photos.core.model.FreeUpKeepReason
import com.nextcloud.photos.core.model.FreeUpOptions
import com.nextcloud.photos.core.model.ServerMediaFile
import java.time.Instant
import java.time.ZoneId

/**
 * Which of the device's photos and videos may be removed because they are safely on the server (SPEC §7.18.8, as iOS
 * §7.18.8 and §22.1 `DeviceCleanup`). Nothing is ever deleted on the server.
 *
 * A file is offered only when all of these hold:
 * 1. the keep options let it go: favourites, recent photos ([keepReason]);
 * 2. the device's file is still the one that was backed up: MediaStore has it with the ledger's size and modification
 *    time ([sameFile]);
 * 3. the ledger has it as uploaded or found on the server, with a server path ([isComplete]);
 * 4. the server lists that path right now with exactly the device's size and the recorded file id ([isVerified]);
 * 5. right before the removal all of this is checked again, and where the server keeps a checksum of the file
 *    (`oc:checksums`) the device's bytes are hashed and must match ([checksumMatches]); a file that cannot be read
 *    then stays.
 */
object DeviceCleanup {
    private const val DAY = 86_400_000L
    private const val WEEK_DAYS = 7
    private const val MONTH_DAYS = 30
    private const val THREE = 3L
    private const val SIX = 6L
    private val WHITESPACE = Regex("\\s+")

    /** The oldest capture time (epoch milliseconds) that still counts as recent; null when age keeps nothing. */
    fun cutoff(period: FreeUpKeepPeriod, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val local = Instant.ofEpochMilli(now).atZone(zone)
        return when (period) {
            FreeUpKeepPeriod.NONE -> null
            FreeUpKeepPeriod.WEEK -> now - WEEK_DAYS * DAY
            FreeUpKeepPeriod.MONTH -> now - MONTH_DAYS * DAY
            FreeUpKeepPeriod.THREE_MONTHS -> local.minusMonths(THREE).toInstant().toEpochMilli()
            FreeUpKeepPeriod.SIX_MONTHS -> local.minusMonths(SIX).toInstant().toEpochMilli()
            FreeUpKeepPeriod.YEAR -> local.minusYears(1).toInstant().toEpochMilli()
        }
    }

    /** Taken in the period the user keeps; a file without a capture time counts as recent unless nothing is kept. */
    fun isRecent(takenAt: Long?, period: FreeUpKeepPeriod, now: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val cutoff = cutoff(period, now, zone) ?: return false
        return takenAt == null || takenAt > cutoff
    }

    /** The device's file is the one the ledger has: same id and volume, size and modification time, not empty. */
    fun sameFile(item: BackupLedgerItem, device: DeviceMedia): Boolean = device.id == item.mediaStoreId &&
        device.volume == item.volume && device.size > 0 && device.size == item.size &&
        device.dateModified == item.dateModified

    /** The ledger has the file as on the server (uploaded or matched), on the device, with a server path. */
    fun isComplete(item: BackupLedgerItem): Boolean =
        item.present && item.mediaStoreId != null && item.state.isOnServer && !item.remotePath.isNullOrBlank()

    /** Why the file stays before the server is asked; null when only the server's listing decides. */
    fun keepReason(
        item: BackupLedgerItem,
        device: DeviceMedia,
        options: FreeUpOptions,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): FreeUpKeepReason? = when {
        options.keepFavorites && device.favorite -> FreeUpKeepReason.FAVORITE
        isRecent(device.dateTaken, options.keepRecent, now, zone) -> FreeUpKeepReason.RECENT
        !sameFile(item, device) -> FreeUpKeepReason.CHANGED
        !isComplete(item) -> FreeUpKeepReason.INCOMPLETE
        else -> null
    }

    /** "/InstantUpload/Camera/IMG_1.jpg" whatever slashes a path has around it. */
    fun normalized(path: String): String = "/" + path.trim('/')

    /** The server folder whose listing shows [path]. */
    fun folder(path: String): String = normalized(path).substringBeforeLast('/').ifEmpty { "/" }

    /** The folders whose listing a check of [items] needs. */
    fun folders(items: Collection<BackupLedgerItem>): Set<String> =
        items.mapNotNull { it.remotePath?.let(::folder) }.toSortedSet()

    /**
     * The server's file of [item] in [listing] (normalized path → file): the file at the ledger's server path, and when
     * the ledger recorded a file id, the file with that id (a file replaced on the server has another id).
     */
    fun serverFile(item: BackupLedgerItem, listing: Map<String, ServerMediaFile>): ServerMediaFile? {
        val path = item.remotePath?.takeIf { it.isNotBlank() } ?: return null
        val file = listing[normalized(path)] ?: return null
        val recorded = item.remoteFileId
        return file.takeIf { recorded == null || it.fileId == recorded }
    }

    /** The server lists the file of [item] with exactly the device's size (and the recorded id). */
    fun isVerified(item: BackupLedgerItem, device: DeviceMedia, listing: Map<String, ServerMediaFile>): Boolean {
        if (!isComplete(item) || !sameFile(item, device)) return false
        val file = serverFile(item, listing) ?: return false
        return file.size > 0 && file.size == device.size
    }

    /** The strongest checksum the server keeps of [file] that the device can compute, null when it keeps none. */
    fun expectedChecksum(file: ServerMediaFile): ServerChecksum? =
        ServerChecksums.strongest(file.checksums.flatMap { it.trim().split(WHITESPACE) }.filter { it.isNotEmpty() })

    /** The device's hash [local] (null: the file could not be read) is the server's. */
    fun checksumMatches(expected: ServerChecksum, local: String?): Boolean =
        local != null && local.equals(expected.hex, ignoreCase = true)
}
