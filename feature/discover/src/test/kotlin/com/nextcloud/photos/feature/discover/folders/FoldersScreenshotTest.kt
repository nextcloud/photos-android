/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.folders

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.Folder
import com.nextcloud.photos.core.model.FolderPreview
import com.nextcloud.photos.core.model.FolderView
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Folders view and "Shared with you" (FS-1, FS-2): folder cards with mosaics, the strip and the breadcrumb. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class FoldersScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val images = FolderImages { preview, modifier ->
        Box(modifier.background(COLORS[(preview.fileId % COLORS.size).toInt()]))
    }

    private fun previews(vararg ids: Long) = ids.map { FolderPreview(it, "e$it") }

    private val own = FoldersUiState(
        view = FolderView.FOLDERS,
        path = "/",
        subfolders = listOf(
            Folder(FolderView.FOLDERS, "/InstantUpload", "InstantUpload", previews = previews(1, 2, 3, 4)),
            Folder(FolderView.FOLDERS, "/Photos", "Photos", previews = previews(5, 6, 7, 8)),
            Folder(FolderView.FOLDERS, "/Scans", "Scans", previews = previews(9)),
            Folder(FolderView.FOLDERS, "/Talk", "Talk"),
        ),
    )

    private val shared = FoldersUiState(
        view = FolderView.SHARED,
        path = "/",
        subfolders = listOf(
            Folder(
                FolderView.SHARED,
                "/Lisbon 2025",
                "Lisbon 2025",
                mountType = "shared",
                ownerName = "Bob Example",
                previews = previews(2, 3, 5, 7),
            ),
            Folder(FolderView.SHARED, "/Family", "Family", mountType = "group", previews = previews(4)),
            Folder(
                FolderView.SHARED,
                "/Wedding photos",
                "Wedding photos",
                mountType = "shared",
                ownerName = "Anna Lima",
            ),
        ),
    )

    private fun grid(state: FoldersUiState, darkTheme: Boolean = false) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface { FolderGrid(state, images, onOpen = {}) }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun folders() = grid(own)

    @Test
    @Config(qualifiers = "+night")
    fun foldersDark() = grid(own, darkTheme = true)

    @Test
    fun sharedWithYou() = grid(shared)

    @Test
    @Config(qualifiers = "+night")
    fun sharedWithYouDark() = grid(shared, darkTheme = true)

    @Test
    fun nothingSharedWithYou() = grid(FoldersUiState(view = FolderView.SHARED))

    @Test
    fun folderWithoutPhotos() = grid(FoldersUiState(view = FolderView.FOLDERS, path = "/Documents"))

    private fun header(darkTheme: Boolean) {
        compose.setContent {
            PhotosTheme(darkTheme = darkTheme) {
                Surface {
                    Column {
                        FolderBreadcrumb(FolderView.FOLDERS, "/Photos/2025/Lisbon", onOpen = {})
                        FolderStrip(
                            own.subfolders.map { it.copy(path = "/Photos/2025/Lisbon/${it.name}") },
                            images,
                            onOpen = {},
                        )
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    @Test
    fun breadcrumbAndSubfolders() = header(darkTheme = false)

    @Test
    @Config(qualifiers = "+night")
    fun breadcrumbAndSubfoldersDark() = header(darkTheme = true)

    private companion object {
        val COLORS = listOf(Color(0xFF4E7A9B), Color(0xFFB5835A), Color(0xFF6B8E5A), Color(0xFF8C6BA8))
    }
}
