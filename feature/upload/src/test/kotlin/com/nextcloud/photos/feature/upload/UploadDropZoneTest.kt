/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import android.content.ClipData
import android.content.ClipDescription
import android.net.Uri
import android.view.DragEvent
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.designsystem.PhotosTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.DragEventBuilder

/** The drop target in the window (SPEC §6.6, §7.24): highlighted while a drag it takes is over it, then the drop. */
@RunWith(AndroidJUnit4::class)
class UploadDropZoneTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var view: View
    private val dropped = mutableListOf<DragEvent>()

    private val description = ClipDescription("photos", arrayOf("image/jpeg"))
    private val clip = ClipData(description, ClipData.Item(Uri.parse("content://files/a.jpg")))

    private fun setContent(accepts: Boolean) {
        composeRule.setContent {
            view = LocalView.current
            PhotosTheme {
                Box(Modifier.size(400.dp)) {
                    UploadDropZone(
                        accepts = { accepts },
                        onDrop = {
                            dropped += it
                            true
                        },
                        hint = DropHint.UPLOAD,
                        modifier = Modifier.fillMaxSize(),
                    ) {}
                }
            }
        }
    }

    private fun send(action: Int, withData: Boolean = false) {
        val event = DragEventBuilder.newBuilder()
            .setAction(action)
            .setX(POINT)
            .setY(POINT)
            .setClipDescription(description)
            .apply { if (withData) setClipData(clip) }
            .build()
        composeRule.runOnUiThread { view.dispatchDragEvent(event) }
        composeRule.waitForIdle()
    }

    @Test
    fun aDragOfPhotosIsHighlightedAndDropped() {
        setContent(accepts = true)
        send(DragEvent.ACTION_DRAG_STARTED)
        send(DragEvent.ACTION_DRAG_ENTERED)
        send(DragEvent.ACTION_DRAG_LOCATION)

        composeRule.onNodeWithTextExists(HINT)

        send(DragEvent.ACTION_DROP, withData = true)
        send(DragEvent.ACTION_DRAG_ENDED)

        assertEquals(1, dropped.size)
        assertEquals(clip.getItemAt(0).uri, dropped.single().clipData.getItemAt(0).uri)
        composeRule.onNodeWithTextGone(HINT)
    }

    @Test
    fun aDragItDoesNotTakeIsNotHighlighted() {
        setContent(accepts = false)
        send(DragEvent.ACTION_DRAG_STARTED)
        send(DragEvent.ACTION_DRAG_ENTERED)
        send(DragEvent.ACTION_DRAG_LOCATION)

        composeRule.onNodeWithTextGone(HINT)
        send(DragEvent.ACTION_DROP, withData = true)
        assertTrue(dropped.isEmpty())
    }

    private companion object {
        const val POINT = 100f
        const val HINT = "Drop to upload to Nextcloud"
    }
}

private fun ComposeContentTestRule.onNodeWithTextExists(text: String) {
    assertEquals(1, onAllNodes(hasText(text)).fetchSemanticsNodes().size)
}

private fun ComposeContentTestRule.onNodeWithTextGone(text: String) {
    assertEquals(0, onAllNodes(hasText(text)).fetchSemanticsNodes().size)
}
