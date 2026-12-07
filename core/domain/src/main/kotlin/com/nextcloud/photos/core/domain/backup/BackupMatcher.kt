/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupMatch
import com.nextcloud.photos.core.model.ServerMediaFile
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** A server file that may be the device file, and the layer that found it (SPEC §7.18.4). */
data class MatchProposal(val file: ServerMediaFile, val by: BackupMatch)

/**
 * The rules of duplicate protection (SPEC §7.18.4, as iOS §7.18.4 `BackupMatcher`), pure so that every layer is
 * unit-tested. The server is the source of truth; what the rules propose is checked against a server checksum where
 * the server has one (`ServerChecksums`), by the caller, which reads the device file.
 *
 * Android differs from iOS in one point: Android uploads the device file's bytes as they are (no conversion, no
 * renamed resources), and the Files app keeps them too, so every server rule asks for the **same byte size**; the
 * name only tells EXIF times read without their offset apart from other photos ("size + capture time + name").
 */
object BackupMatcher {
    /** Seconds of tolerance when comparing times, as iOS. */
    const val TOLERANCE_SECONDS = 1.5

    /** Capture times read without their time zone are off by whole hours, at most this many (as iOS). */
    const val MAX_SHIFT_HOURS = 14

    private const val SECONDS_PER_HOUR = 3600L
    private const val MILLIS_PER_SECOND = 1000.0

    /** Camera RAW extensions (lower case): a RAW file and its JPEG share name and second, never bytes. */
    private val rawExtensions = setOf(
        "dng", "cr2", "cr3", "crw", "nef", "nrw", "arw", "srf", "sr2", "raf", "orf", "rw2", "raw", "rwl", "pef", "srw",
        "x3f", "3fr", "erf", "kdc", "dcr", "mos", "mrw", "iiq", "gpr",
    )
    private val digits = Regex("\\d+")

    /**
     * Layer 1, the own ledger: a row of another device file that is on the server with the same bytes (a copy of the
     * photo in another backed-up folder, or the same file after its MediaStore row changed). Same size, and the same
     * SHA-256 where both are known, else the same name and the same capture or modification time.
     */
    fun ownUpload(item: BackupLedgerItem, onServer: List<BackupLedgerItem>): BackupLedgerItem? = onServer.firstOrNull {
        it.rowId != item.rowId && it.state.isOnServer && it.size == item.size && sameContent(item, it)
    }

    private fun sameContent(item: BackupLedgerItem, other: BackupLedgerItem): Boolean {
        val hash = item.contentHash
        val otherHash = other.contentHash
        if (hash != null && otherHash != null) return hash.equals(otherHash, ignoreCase = true)
        return item.displayName.equals(other.displayName, ignoreCase = true) &&
            ((item.dateTaken != null && item.dateTaken == other.dateTaken) || item.dateModified == other.dateModified)
    }

    /**
     * Layers 2, 3 and 5, a known path: the server file in [files] (the files of [path]'s folder) that is the device
     * file at [path]. That is the file of this name with the same size, or a copy the Files app (or this app) named
     * " (n)" when the name was taken, with the same size and modification time.
     */
    fun inFolder(item: BackupLedgerItem, path: String, files: List<ServerMediaFile>): ServerMediaFile? {
        val name = path.substringAfterLast('/')
        return files.firstOrNull { it.name == name && it.size == item.size }
            ?: files.firstOrNull {
                val modified = it.lastModified
                it.size == item.size && FilesNameCollision.isCopyOf(it.name, name) &&
                    modified != null && abs(modified - item.dateModified) < TOLERANCE_SECONDS
            }
    }

    /** Device times in seconds a server file may carry: `DATE_TAKEN` (EXIF with its offset) and `DATE_MODIFIED`. */
    fun deviceTimes(item: BackupLedgerItem): List<Double> =
        listOfNotNull(item.dateTaken?.let { it / MILLIS_PER_SECOND }, item.dateModified.toDouble()).distinct()

    /** The seconds layer 4 has to search around [item]: its times, and the hours a shifted EXIF time can be off. */
    fun searchSpan(item: BackupLedgerItem): LongRange {
        val times = deviceTimes(item)
        val margin = MAX_SHIFT_HOURS * SECONDS_PER_HOUR + TOLERANCE_SECONDS.roundToLong() + 1
        return (times.min().toLong() - margin)..(times.max().toLong() + margin)
    }

    /**
     * Layer 4, the server by time (as iOS `BackupMatcher.match`): server files that have this device file's bytes,
     * best first, from [candidates] found by a time SEARCH over the whole home.
     *
     * 1. Same kind, a time equal to a device time (either server time, ± [TOLERANCE_SECONDS]) and the same size →
     *    [BackupMatch.SERVER_TIME_SIZE]. The Files app sends the file's modification time, so its uploads match here.
     * 2. Same kind and size, the capture time off by whole hours (≤ [MAX_SHIFT_HOURS], minutes and seconds equal) and
     *    names that agree → [BackupMatch.SERVER_TIME_NAME]: EXIF local time the server read without its offset.
     *
     * A RAW file and a JPEG or HEIC are never the same file.
     */
    fun byTime(item: BackupLedgerItem, candidates: List<ServerMediaFile>): List<MatchProposal> {
        val times = deviceTimes(item)
        val raw = isRaw(item.displayName)
        val fitting = candidates.filter { it.video == item.video && isRaw(it.name) == raw && it.size == item.size }
        val exact = fitting.filter { file -> serverTimes(file).any { server -> times.any { near(server, it) } } }
        val shifted = (fitting - exact.toSet()).filter { file ->
            namesAgree(item.displayName, file.name) &&
                serverTimes(file).any { server -> times.any { shifted(server, it) } }
        }
        return exact.map { MatchProposal(it, BackupMatch.SERVER_TIME_SIZE) } +
            shifted.map { MatchProposal(it, BackupMatch.SERVER_TIME_NAME) }
    }

    private fun serverTimes(file: ServerMediaFile): List<Double> =
        listOfNotNull(file.originalDateTime, file.lastModified).map(Long::toDouble)

    private fun near(a: Double, b: Double) = abs(a - b) < TOLERANCE_SECONDS

    private fun shifted(server: Double, device: Double): Boolean {
        val difference = server - device
        val hours = Math.round(difference / SECONDS_PER_HOUR)
        return hours != 0L && abs(hours) <= MAX_SHIFT_HOURS &&
            abs(difference - hours * SECONDS_PER_HOUR) < TOLERANCE_SECONDS
    }

    fun isRaw(name: String): Boolean = name.substringAfterLast('.', "").lowercase(Locale.ROOT) in rawExtensions

    /**
     * Whether a server name can stand for the device name (as iOS): the same name without extension and case (also
     * a Files " (2)" copy of it), or a name with every digit run of the device name ("PXL_20240501_123045123").
     */
    fun namesAgree(local: String, server: String): Boolean {
        val localStem = stem(local)
        val serverStem = stem(server)
        if (localStem == serverStem || FilesNameCollision.isCopyOf(serverStem, localStem)) return true
        val numbers = digits.findAll(localStem).map { it.value }.toList()
        val serverNumbers = digits.findAll(serverStem).map { it.value }.toSet()
        return numbers.isNotEmpty() && numbers.all { it in serverNumbers }
    }

    private fun stem(name: String): String = name.substringBeforeLast('.').lowercase(Locale.ROOT)
}
