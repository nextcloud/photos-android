/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.home

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.FolderView
import com.nextcloud.photos.core.model.TimelineFilter
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Collections tab is list-detail on expanded windows only (SPEC §6.1, Material 3 pane scaffold directive). */
@RunWith(AndroidJUnit4::class)
class CollectionsPaneTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show(initial: OpenCollection? = OpenCollection.Filter(TimelineFilter.FAVORITES)) {
        compose.setContent {
            PhotosTheme {
                CollectionsPane(
                    list = { selected, onOpen ->
                        Column {
                            Text("List, selected ${(selected as? OpenCollection.Filter)?.filter}")
                            Button(onClick = { onOpen(OpenCollection.Filter(TimelineFilter.VIDEOS)) }) {
                                Text("Open videos")
                            }
                        }
                    },
                    detail = { open, _, _ -> Text("Detail ${(open as OpenCollection.Filter).filter}") },
                    initial = initial,
                )
            }
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun compactShowsOnlyTheCollection() {
        show()
        compose.onNodeWithText("Detail FAVORITES").assertExists()
        compose.onNodeWithText("List", substring = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w700dp-h1000dp")
    fun mediumShowsOnlyTheCollection() {
        show()
        compose.onNodeWithText("Detail FAVORITES").assertExists()
        compose.onNodeWithText("List", substring = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w1200dp-h800dp")
    fun expandedShowsListAndCollection() {
        show()
        compose.onNodeWithText("Detail FAVORITES").assertExists()
        compose.onNodeWithText("List, selected FAVORITES").assertExists()
    }

    @Test
    @Config(qualifiers = "w1200dp-h800dp")
    fun expandedShowsAPlaceholderUntilACollectionIsChosen() {
        show(initial = null)
        compose.onNodeWithText("List, selected null").assertExists()
        compose.onNodeWithText("Choose a collection").assertExists()
    }

    @Test
    @Config(qualifiers = "w1200dp-h800dp")
    fun anotherCollectionReplacesTheOpenOne() {
        show()
        compose.onNodeWithText("Open videos").performClick()
        compose.onNodeWithText("Detail VIDEOS").assertExists()
        compose.onNodeWithText("Detail FAVORITES").assertDoesNotExist()
        // Back goes to the list, not to Favourites.
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Choose a collection").assertExists()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun showInFolderOpensTheFolderAndBackGoesUp() {
        compose.setContent {
            PhotosTheme {
                CollectionsPane(
                    list = { _, _ -> Text("List") },
                    detail = { open, _, _ ->
                        val folder = open as OpenCollection.Folder
                        Text("Folder ${folder.path} ${folder.highlight}")
                    },
                    request = OpenCollection.Folder(FolderView.FOLDERS, "/Photos/2025", highlight = 42),
                )
            }
        }
        compose.onNodeWithText("Folder /Photos/2025 42").assertExists()
        val back = {
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
        }
        back()
        compose.onNodeWithText("Folder /Photos null").assertExists()
        back()
        compose.onNodeWithText("Folder / null").assertExists()
        back()
        compose.onNodeWithText("List").assertExists()
    }
}
