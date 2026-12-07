/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupMatch
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.DeviceMedia
import com.nextcloud.photos.core.model.FreeUpKeepPeriod
import com.nextcloud.photos.core.model.FreeUpKeepReason
import com.nextcloud.photos.core.model.FreeUpOptions
import com.nextcloud.photos.core.model.ServerMediaFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import kotlin.random.Random

/** Which device photos "Free up space" may offer (SPEC §7.18.8): the rules, and that nothing unverified passes. */
class DeviceCleanupTest {
    private val utc = ZoneOffset.UTC
    private val now = 1_797_336_000_000L // 2026-12-15 12:00 UTC
    private val old = now - 400 * DAY

    private fun item(
        id: Long = 1,
        state: BackupState = BackupState.UPLOADED,
        size: Long = 1000,
        modified: Long = old / 1000,
        remotePath: String? = "/InstantUpload/Camera/IMG_$id.jpg",
        fileId: Long? = 10 + id,
        present: Boolean = true,
    ) = BackupLedgerItem(
        mediaStoreId = id,
        volume = "external_primary",
        relativePath = "DCIM/Camera/",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        video = false,
        size = size,
        dateTaken = old,
        dateModified = modified,
        dateAdded = modified,
        generationAdded = null,
        generationModified = null,
        folder = "DCIM/Camera/",
        state = state,
        remotePath = remotePath,
        remoteFileId = fileId,
        present = present,
        firstSeen = 0,
        updatedAt = 0,
        rowId = id,
    )

    private fun device(
        item: BackupLedgerItem,
        size: Long = item.size,
        modified: Long = item.dateModified,
        taken: Long? = item.dateTaken,
        favorite: Boolean = false,
    ) = DeviceMedia(
        id = item.mediaStoreId!!,
        volume = item.volume,
        relativePath = item.relativePath,
        displayName = item.displayName,
        mimeType = item.mimeType,
        video = item.video,
        size = size,
        dateTaken = taken,
        dateModified = modified,
        dateAdded = item.dateAdded,
        favorite = favorite,
    )

    private fun server(item: BackupLedgerItem, size: Long = item.size, fileId: Long = item.remoteFileId ?: 99) =
        ServerMediaFile(fileId = fileId, path = item.remotePath!!, mimeType = "image/jpeg", size = size)

    private fun listing(vararg files: ServerMediaFile) = files.associateBy { DeviceCleanup.normalized(it.path) }

    @Test
    fun recentPeriods() {
        assertNull(DeviceCleanup.cutoff(FreeUpKeepPeriod.NONE, now, utc))
        assertEquals(now - 7 * DAY, DeviceCleanup.cutoff(FreeUpKeepPeriod.WEEK, now, utc))
        assertEquals(now - 30 * DAY, DeviceCleanup.cutoff(FreeUpKeepPeriod.MONTH, now, utc))
        // 2026-09-15, 2026-06-15, 2025-12-15 at 12:00 UTC
        assertEquals(1_789_473_600_000L, DeviceCleanup.cutoff(FreeUpKeepPeriod.THREE_MONTHS, now, utc))
        assertEquals(1_781_524_800_000L, DeviceCleanup.cutoff(FreeUpKeepPeriod.SIX_MONTHS, now, utc))
        assertEquals(1_765_800_000_000L, DeviceCleanup.cutoff(FreeUpKeepPeriod.YEAR, now, utc))

        assertTrue(DeviceCleanup.isRecent(now - DAY, FreeUpKeepPeriod.MONTH, now, utc))
        assertFalse(DeviceCleanup.isRecent(now - 31 * DAY, FreeUpKeepPeriod.MONTH, now, utc))
        assertTrue("no date counts as recent", DeviceCleanup.isRecent(null, FreeUpKeepPeriod.WEEK, now, utc))
        assertFalse(DeviceCleanup.isRecent(null, FreeUpKeepPeriod.NONE, now, utc))
        assertFalse(DeviceCleanup.isRecent(now, FreeUpKeepPeriod.NONE, now, utc))
    }

    @Test
    fun keepReasonsInTheirOrder() {
        val options = FreeUpOptions()
        val item = item()
        assertNull(DeviceCleanup.keepReason(item, device(item), options, now, utc))
        assertEquals(
            FreeUpKeepReason.FAVORITE,
            DeviceCleanup.keepReason(item, device(item, favorite = true, taken = now), options, now, utc),
        )
        assertNull(
            "favourites go when not kept",
            DeviceCleanup.keepReason(
                item,
                device(item, favorite = true),
                options.copy(keepFavorites = false),
                now,
                utc,
            ),
        )
        assertEquals(
            FreeUpKeepReason.RECENT,
            DeviceCleanup.keepReason(item, device(item, taken = now - DAY, size = 1), options, now, utc),
        )
        assertEquals(
            FreeUpKeepReason.RECENT,
            DeviceCleanup.keepReason(item, device(item, taken = null), options, now, utc),
        )
        assertEquals(
            FreeUpKeepReason.CHANGED,
            DeviceCleanup.keepReason(item, device(item, size = 1001), options, now, utc),
        )
        assertEquals(
            FreeUpKeepReason.CHANGED,
            DeviceCleanup.keepReason(item, device(item, modified = item.dateModified + 1), options, now, utc),
        )
        for (state in BackupState.entries.filterNot { it.isOnServer }) {
            val waiting = item(state = state)
            assertEquals(
                state.name,
                FreeUpKeepReason.INCOMPLETE,
                DeviceCleanup.keepReason(waiting, device(waiting), options, now, utc),
            )
        }
        val noPath = item(state = BackupState.MATCHED, remotePath = null).copy(matchedBy = BackupMatch.FILES_APP)
        assertEquals(FreeUpKeepReason.INCOMPLETE, DeviceCleanup.keepReason(noPath, device(noPath), options, now, utc))
        val gone = item(present = false)
        assertEquals(FreeUpKeepReason.INCOMPLETE, DeviceCleanup.keepReason(gone, device(gone), options, now, utc))
    }

    @Test
    fun verifiedOnlyWithTheSameSizeAndFileIdAtTheRecordedPath() {
        val item = item()
        val device = device(item)
        assertTrue(DeviceCleanup.isVerified(item, device, listing(server(item))))
        assertFalse("missing on the server", DeviceCleanup.isVerified(item, device, emptyMap()))
        assertFalse("other size", DeviceCleanup.isVerified(item, device, listing(server(item, size = 999))))
        assertFalse("replaced on the server", DeviceCleanup.isVerified(item, device, listing(server(item, fileId = 5))))
        assertFalse(
            "elsewhere on the server",
            DeviceCleanup.isVerified(item, device, listing(server(item).copy(path = "/Photos/IMG_1.jpg"))),
        )
        assertFalse(
            "the device's file changed",
            DeviceCleanup.isVerified(item, device(item, size = 1001), listing(server(item, size = 1001))),
        )
        val empty = item(size = 0)
        assertFalse("empty files", DeviceCleanup.isVerified(empty, device(empty), listing(server(empty))))
        val waiting = item(state = BackupState.QUEUED)
        assertFalse("not backed up", DeviceCleanup.isVerified(waiting, device(waiting), listing(server(waiting))))

        val noId = item(fileId = null)
        assertTrue("no recorded id: path and size", DeviceCleanup.isVerified(noId, device(noId), listing(server(noId))))
        val slashes = item(remotePath = "InstantUpload/Camera/IMG_1.jpg/")
        assertTrue(DeviceCleanup.isVerified(slashes, device(slashes), listing(server(item))))
    }

    @Test
    fun checksums() {
        val file = server(item()).copy(checksums = listOf("SHA1:aa11 MD5:bb22 ADLER32:cc33"))
        val expected = DeviceCleanup.expectedChecksum(file)!!
        assertEquals(ChecksumAlgorithm.SHA1, expected.algorithm)
        assertEquals("aa11", expected.hex)
        assertEquals(
            ChecksumAlgorithm.SHA256,
            DeviceCleanup.expectedChecksum(file.copy(checksums = listOf("MD5:bb22", "SHA256:dd44")))!!.algorithm,
        )
        assertNull(DeviceCleanup.expectedChecksum(file.copy(checksums = listOf("ADLER32:cc33"))))
        assertNull(DeviceCleanup.expectedChecksum(file.copy(checksums = emptyList())))

        assertTrue(DeviceCleanup.checksumMatches(expected, "AA11"))
        assertFalse(DeviceCleanup.checksumMatches(expected, "aa12"))
        assertFalse("an unreadable file is not verified", DeviceCleanup.checksumMatches(expected, null))
    }

    @Test
    fun folders() {
        assertEquals(
            setOf("/InstantUpload/Camera", "/"),
            DeviceCleanup.folders(
                listOf(item(1), item(2), item(3, remotePath = "/IMG_3.jpg"), item(4, remotePath = null)),
            ),
        )
    }

    /**
     * Whatever the ledger, the device and the server say: a file that passes [DeviceCleanup.keepReason] and
     * [DeviceCleanup.isVerified] is on the server at its recorded path, with its id, with exactly the size the device
     * has, and the device's file is the one that was backed up.
     */
    @Test
    fun nothingUnverifiedEverPasses() {
        val random = Random(SEED)
        var passed = 0
        repeat(RUNS) { run ->
            val item = item(
                id = run.toLong() + 1,
                state = BackupState.entries.random(random),
                size = random.nextLong(0, 3),
                modified = old / 1000 + random.nextLong(0, 2),
                remotePath = listOf(null, "", "/InstantUpload/Camera/IMG_${run + 1}.jpg").random(random),
                fileId = listOf(null, 11L + run).random(random),
                present = random.nextBoolean(),
            )
            val device = device(
                item,
                size = random.nextLong(0, 3),
                modified = old / 1000 + random.nextLong(0, 2),
                taken = listOf(null, old, now - DAY).random(random),
                favorite = random.nextBoolean(),
            )
            val serverFile = ServerMediaFile(
                fileId = listOf(11L + run, 5L).random(random),
                path = listOf("/InstantUpload/Camera/IMG_${run + 1}.jpg", "/Other/IMG_${run + 1}.jpg").random(random),
                mimeType = "image/jpeg",
                size = random.nextLong(0, 3),
            )
            val listing = if (random.nextInt(4) == 0) emptyMap() else listing(serverFile)
            val options = FreeUpOptions(FreeUpKeepPeriod.entries.random(random), random.nextBoolean())
            val offered = DeviceCleanup.keepReason(item, device, options, now, utc) == null &&
                DeviceCleanup.isVerified(item, device, listing)
            if (offered) {
                passed++
                val onServer = listing.getValue(DeviceCleanup.normalized(item.remotePath!!))
                assertTrue(item.state.isOnServer && item.present)
                assertTrue(onServer.size > 0 && onServer.size == device.size && device.size == item.size)
                assertEquals(item.dateModified, device.dateModified)
                assertTrue(item.remoteFileId == null || item.remoteFileId == onServer.fileId)
                assertTrue(!options.keepFavorites || !device.favorite)
                assertFalse(DeviceCleanup.isRecent(device.dateTaken, options.keepRecent, now, utc))
            }
        }
        assertTrue("some pass, so the test sees both sides ($passed)", passed > 0)
    }

    private companion object {
        const val DAY = 86_400_000L
        const val SEED = 7_18_8
        const val RUNS = 20_000
    }
}
