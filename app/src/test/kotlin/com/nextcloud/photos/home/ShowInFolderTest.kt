/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.navigation3.runtime.NavKey
import com.nextcloud.photos.backToHome
import com.nextcloud.photos.core.model.FolderView
import com.nextcloud.photos.navigation.HomeRoute
import com.nextcloud.photos.navigation.LoginRoute
import com.nextcloud.photos.navigation.MemoryRoute
import com.nextcloud.photos.navigation.ViewerRoute
import org.junit.Assert.assertEquals
import org.junit.Test

/** "Show in folder" (FS-3): the viewer closes, and Collections opens the folder below its parents. */
class ShowInFolderTest {
    @Test
    fun aFolderOpensBelowItsParentsWithThePhotoOnTheLastOne() {
        assertEquals(
            listOf(
                FolderKey(FolderView.FOLDERS, "/"),
                FolderKey(FolderView.FOLDERS, "/Photos"),
                FolderKey(FolderView.FOLDERS, "/Photos/2025", highlight = 42),
            ),
            OpenCollection.Folder(FolderView.FOLDERS, "/Photos/2025/", highlight = 42).requestKeys(),
        )
    }

    @Test
    fun theRootOfSharedWithYouIsOneKey() {
        assertEquals(
            listOf(FolderKey(FolderView.SHARED, "/", highlight = 7)),
            OpenCollection.Folder(FolderView.SHARED, "/", highlight = 7).requestKeys(),
        )
    }

    @Test
    fun otherCollectionsAreOneKey() {
        assertEquals(listOf(AlbumKey(3)), OpenCollection.Album(3).requestKeys())
    }

    @Test
    fun everythingOverTheTabsCloses() {
        val stack: MutableList<NavKey> = mutableListOf(HomeRoute, MemoryRoute("m"), ViewerRoute(1, memory = "m"))
        stack.backToHome()
        assertEquals(listOf<NavKey>(HomeRoute), stack)
    }

    @Test
    fun withoutTheTabsNothingChanges() {
        val stack: MutableList<NavKey> = mutableListOf(LoginRoute())
        stack.backToHome()
        assertEquals(listOf<NavKey>(LoginRoute()), stack)
    }
}
