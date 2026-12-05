/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.backup

import com.nextcloud.photos.core.model.BackupFolder
import com.nextcloud.photos.core.model.BackupLedgerItem
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupSkipReason
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.DateSubfolders
import com.nextcloud.photos.core.model.DeviceMedia
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class LedgerPlannerTest {
    private val camera = BackupFolder(relativePath = "DCIM/Camera/", name = "Camera", enabled = true)
    private val since = mapOf(LedgerScope.FolderKey.of(camera) to SINCE)

    private fun scope(folders: List<BackupFolder> = listOf(camera), uploadExisting: Boolean = true) =
        LedgerScope(folders, uploadExisting, since, locale = Locale.ROOT, zone = TimeZone.getTimeZone("UTC"))

    private fun planner(scope: LedgerScope = scope()) = LedgerPlanner(scope)

    private fun photo(
        id: Long = 1,
        relativePath: String = "DCIM/Camera/",
        name: String = "IMG_20191001_083028.jpg",
        video: Boolean = false,
        size: Long = 100,
        dateModified: Long = MODIFIED,
        dateAdded: Long = SINCE + 10,
    ) = DeviceMedia(
        id = id,
        volume = "external_primary",
        relativePath = relativePath,
        displayName = name,
        mimeType = if (video) "video/mp4" else "image/jpeg",
        video = video,
        size = size,
        dateTaken = null,
        dateModified = dateModified,
        dateAdded = dateAdded,
        generationAdded = 5,
        generationModified = 5,
    )

    private fun LedgerChange.item(): BackupLedgerItem = (this as LedgerChange.Upsert).item

    private fun stored(change: LedgerChange, rowId: Long = 7) = change.item().copy(rowId = rowId)

    @Test
    fun aNewCameraPhotoWaitsWithTheFilesAppsRemotePath() {
        val item = planner().found(photo(), null, null, NOW).item()
        assertEquals(BackupState.PENDING, item.state)
        assertEquals("/InstantUpload/Camera/IMG_20191001_083028.jpg", item.remotePath)
        assertEquals("DCIM/Camera/", item.folder)
        assertEquals(1L, item.mediaStoreId)
        assertEquals(5L, item.generationModified)
        assertTrue(item.present)
        assertEquals(NOW, item.firstSeen)
    }

    @Test
    fun subfoldersKeepTheirPathBelowTheRemoteFolder() {
        val item = planner().found(photo(relativePath = "DCIM/Camera/Trip/"), null, null, NOW).item()
        assertEquals("/InstantUpload/Camera/Trip/IMG_20191001_083028.jpg", item.remotePath)
        assertEquals("DCIM/Camera/", item.folder)
    }

    @Test
    fun theOutermostFolderThatIsOnDecides() {
        val trip = BackupFolder(relativePath = "DCIM/Camera/Trip/", name = "Trip", enabled = true, remotePath = "/Trip")
        val item = planner(scope(listOf(trip, camera)))
            .found(photo(relativePath = "dcim/camera/Trip/"), null, null, NOW)
        assertEquals("/InstantUpload/Camera/Trip/IMG_20191001_083028.jpg", item.item().remotePath)
    }

    @Test
    fun dateSubfoldersUseExifForJpegAndTheModificationTimeOtherwise() {
        val dated = camera.copy(dateSubfolders = DateSubfolders.YEAR_MONTH)
        val planner = planner(scope(listOf(dated)))
        assertTrue(planner.needsExif(photo(), null))
        val video = photo(name = "VID.mp4", video = true)
        assertFalse("videos are dated by their modification time", planner.needsExif(video, null))
        assertFalse(planner(scope()).needsExif(photo(), null))

        val item = planner.found(photo(), null, "2019:10:01 08:30:28", NOW).item()
        assertEquals("/InstantUpload/Camera/2019/10/IMG_20191001_083028.jpg", item.remotePath)
        assertEquals("2019:10:01 08:30:28", item.exifDateTime)
        assertFalse("read once", planner.needsExif(photo(), item))
        assertTrue("read again after a change", planner.needsExif(photo(size = 200), item))

        // 2026-12-05 UTC
        assertEquals("/InstantUpload/Camera/2026/12/VID.mp4", planner.found(video, null, null, NOW).item().remotePath)
        val noExif = planner.found(photo(id = 3), null, "", NOW).item()
        assertEquals("/InstantUpload/Camera/2026/12/IMG_20191001_083028.jpg", noExif.remotePath)
    }

    @Test
    fun filesOutsideTheBackedUpFoldersOrKindsAreLeftOut() {
        assertEquals(LedgerChange.None, planner().found(photo(relativePath = "Pictures/Screenshots/"), null, null, NOW))
        assertEquals(LedgerChange.None, planner().found(photo(relativePath = "DCIM/CameraRoll/"), null, null, NOW))
        val noVideos = scope(listOf(camera.copy(videos = false)))
        assertEquals(LedgerChange.None, planner(noVideos).found(photo(video = true), null, null, NOW))
    }

    @Test
    fun existingPhotosAreSkippedWhenOnlyNewOnesAreWanted() {
        val onlyNew = planner(scope(uploadExisting = false))
        val old = onlyNew.found(photo(dateAdded = SINCE), null, null, NOW).item()
        assertEquals(BackupState.SKIPPED, old.state)
        assertEquals(BackupSkipReason.EXISTING, old.skipReason)
        assertEquals(BackupState.PENDING, onlyNew.found(photo(dateAdded = SINCE + 1), null, null, NOW).item().state)

        // "Upload existing photos" switched on again: the skipped file waits now.
        val again = planner().reassign(old.copy(rowId = 3), NOW + 1).item()
        assertEquals(BackupState.PENDING, again.state)
        assertNull(again.skipReason)
        assertEquals(NOW + 1, again.updatedAt)
        assertEquals(LedgerChange.None, planner().reassign(again, NOW + 2))
    }

    @Test
    fun aChangedFileStartsAgainUnlessItIsOnTheServer() {
        val failed = stored(planner().found(photo(), null, null, NOW)).copy(
            state = BackupState.FAILED,
            attempts = 3,
            lastError = "timeout",
            contentHash = "abc",
        )
        val edited = planner().found(photo(size = 200, dateModified = MODIFIED + 5), failed, null, NOW + 1).item()
        assertEquals(BackupState.PENDING, edited.state)
        assertEquals(0, edited.attempts)
        assertNull(edited.lastError)
        assertNull("the checksum is computed again", edited.contentHash)
        assertEquals(7L, edited.rowId)

        val uploaded = failed.copy(state = BackupState.UPLOADED, remotePath = "/Old/IMG.jpg", remoteFileId = 42)
        val after = planner().found(photo(size = 200, dateModified = MODIFIED + 5), uploaded, null, NOW + 1).item()
        assertEquals(BackupState.UPLOADED, after.state)
        assertEquals("/Old/IMG.jpg", after.remotePath)
        assertEquals(42L, after.remoteFileId)
        assertEquals(200L, after.size)
        assertNull(after.contentHash)
    }

    @Test
    fun anUnchangedFileIsNotWrittenAgain() {
        val item = stored(planner().found(photo(), null, null, NOW))
        assertEquals(LedgerChange.None, planner().found(photo(), item, null, NOW + 1))
        // A rename keeps the state and gets the new remote path.
        val renamed = planner().found(photo(name = "renamed.jpg"), item, null, NOW + 1).item()
        assertEquals("/InstantUpload/Camera/renamed.jpg", renamed.remotePath)
        assertEquals(BackupState.PENDING, renamed.state)
    }

    @Test
    fun goneFilesLoseTheirRowUnlessTheyAreOnTheServer() {
        val pending = stored(planner().found(photo(), null, null, NOW))
        assertEquals(LedgerChange.Delete(7), planner().gone(pending, NOW))
        val matched = pending.copy(state = BackupState.MATCHED)
        val gone = planner().gone(matched, NOW + 1).item()
        assertFalse(gone.present)
        assertEquals(BackupState.MATCHED, gone.state)
        assertEquals(LedgerChange.None, planner().gone(gone, NOW + 2))
        // Moved out of the folders.
        assertEquals(
            LedgerChange.Delete(7),
            planner().found(photo(relativePath = "Pictures/"), pending, null, NOW),
        )
    }

    @Test
    fun aFileOnTheServerShowingUnderANewIdKeepsItsState() {
        val uploaded = stored(planner().found(photo(), null, null, NOW)).copy(
            state = BackupState.UPLOADED,
            present = false,
            mediaStoreId = null,
        )
        val item = planner().found(photo(id = 99), uploaded, null, NOW + 1).item()
        assertEquals(99L, item.mediaStoreId)
        assertEquals(BackupState.UPLOADED, item.state)
        assertTrue(item.present)
    }

    @Test
    fun otherChoicesAssignWaitingRowsAgain() {
        val pending = stored(planner().found(photo(), null, null, NOW))
        val moved = scope(listOf(camera.copy(remotePath = "/Photos/Phone")))
        assertEquals("/Photos/Phone/IMG_20191001_083028.jpg", planner(moved).reassign(pending, NOW).item().remotePath)
        val uploaded = pending.copy(state = BackupState.UPLOADED)
        assertEquals(LedgerChange.None, planner(moved).reassign(uploaded, NOW))
        // The folder was switched off.
        assertEquals(LedgerChange.Delete(7), planner(scope(emptyList())).reassign(pending, NOW))
    }

    @Test
    fun cameraIsBackedUpByDefault() {
        assertEquals(listOf("DCIM/Camera/"), LedgerScope.enabledFolders(BackupSettings()).map { it.relativePath })
        val off = BackupSettings(folders = listOf(camera.copy(enabled = false)))
        assertEquals(emptyList<BackupFolder>(), LedgerScope.enabledFolders(off))
        val screenshots = BackupFolder(relativePath = "Pictures/Screenshots/", name = "Screenshots", enabled = true)
        assertEquals(
            listOf("Pictures/Screenshots/", "DCIM/Camera/"),
            LedgerScope.enabledFolders(BackupSettings(folders = listOf(screenshots))).map { it.relativePath },
        )
    }

    @Test
    fun theSignatureChangesWithEveryChoiceThatMatters() {
        val base = scope().signature("external_primary")
        assertEquals(base, scope().signature("external_primary"))
        assertTrue(base != scope(uploadExisting = false).signature("external_primary"))
        assertTrue(base != scope(listOf(camera.copy(remotePath = "/X"))).signature("external_primary"))
        val dated = scope(listOf(camera.copy(dateSubfolders = DateSubfolders.YEAR)))
        assertTrue(base != dated.signature("external_primary"))
        assertTrue(base != scope(listOf(camera.copy(videos = false))).signature("external_primary"))
    }

    private companion object {
        const val SINCE = 1_700_000_000L

        /** 2026-12-05 08:00 UTC, in seconds. */
        const val MODIFIED = 1_796_457_600L
        const val NOW = 1_800_000_000_000L
    }
}
