/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.folders

import com.nextcloud.photos.core.model.Folder
import com.nextcloud.photos.core.model.FolderView
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a folder offers (FS-1…FS-3): upload, share, "Show in Library". */
class FoldersUiStateTest {
    private fun state(
        view: FolderView,
        path: String,
        folder: Folder? = null,
        timeline: List<String>? = listOf("/Photos"),
    ) = FoldersUiState(view = view, path = path, folder = folder, timelineFolders = timeline, sharingApi = true)

    @Test
    fun ownFoldersOutsideTheTimelineCanBeShownInTheLibrary() {
        assertTrue(state(FolderView.FOLDERS, "/Scans").canShowInLibrary)
        assertFalse(state(FolderView.FOLDERS, "/Photos").canShowInLibrary)
        assertFalse(state(FolderView.FOLDERS, "/Photos/2025").canShowInLibrary)
        assertTrue(state(FolderView.FOLDERS, "/PhotosOld").canShowInLibrary)
        assertFalse(state(FolderView.FOLDERS, "/").canShowInLibrary)
        assertFalse(state(FolderView.FOLDERS, "/Scans", timeline = null).canShowInLibrary)
        assertFalse(state(FolderView.FOLDERS, "/Scans", timeline = listOf("/")).canShowInLibrary)
        // Received shares are partner sharing (SH-8).
        assertFalse(state(FolderView.SHARED, "/Lisbon").canShowInLibrary)
    }

    @Test
    fun uploadAndShareFollowThePermissions() {
        assertFalse(state(FolderView.SHARED, "/").canUpload)
        assertTrue(state(FolderView.FOLDERS, "/").canUpload)
        val readOnly =
            Folder(FolderView.SHARED, "/Lisbon", "Lisbon", fileId = 3, mountType = "shared", permissions = "SG")
        assertFalse(state(FolderView.SHARED, "/Lisbon", readOnly).canUpload)
        assertFalse(state(FolderView.SHARED, "/Lisbon", readOnly).canShare)
        val own = Folder(FolderView.FOLDERS, "/Scans", "Scans", fileId = 4, permissions = "RGDNVCK")
        assertTrue(state(FolderView.FOLDERS, "/Scans", own).canShare)
        assertFalse(state(FolderView.FOLDERS, "/Scans").canShare)
    }
}
