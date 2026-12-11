/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.films.FilmPlan
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The film's video export: the sound's fades and the export dialog. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class FilmExportTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theSoundFadesInAndOutWithThePicture() {
        val fade = FadeAudioProcessor(duration = 20.0)
        assertEquals(0.0, fade.gain(0.0), 1e-9)
        assertEquals(0.5, fade.gain(0.5), 1e-9)
        assertEquals(1.0, fade.gain(10.0), 1e-9)
        assertEquals(0.5, fade.gain(20.0 - FilmPlan.FADE / 2), 1e-9)
        assertEquals(0.0, fade.gain(25.0), 1e-9)
    }

    @Test
    fun theProcessorScalesEverySample() {
        val fade = FadeAudioProcessor(duration = 20.0)
        fade.configure(AudioProcessor.AudioFormat(4, 2, C.ENCODING_PCM_16BIT))
        fade.flush()
        val input = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder())
        repeat(8) { input.putShort(1000) }
        input.flip()
        fade.queueInput(input)
        val output = fade.output
        // 4 frames a second: 0, 0.25, 0.5 and 0.75 s into the fade-in.
        val samples = List(8) { output.getShort().toInt() }
        assertEquals(listOf(0, 0, 250, 250, 500, 500, 750, 750), samples)
    }

    private fun show(state: FilmExportState, onSave: () -> Unit = {}, onSaveToNextcloud: () -> Unit = {}) {
        compose.setContent {
            PhotosTheme {
                FilmExportDialog(
                    state,
                    "1080p · Super 8 · Super 8 music",
                    onShare = {},
                    onSave = onSave,
                    onClose = {},
                    onSaveToNextcloud = onSaveToNextcloud,
                )
            }
        }
    }

    @Test
    fun running() {
        show(FilmExportState.Running(0.4f))
        compose.onNodeWithText("Cancel").assertExists()
        compose.onNode(isDialog()).captureRoboImage()
    }

    @Test
    fun done() {
        var saved = 0
        show(FilmExportState.Done(File("Lisbon.mp4")), onSave = { saved++ })
        compose.onNode(isDialog()).captureRoboImage()
        compose.onNodeWithText("Save to device").performClick()
        assertEquals(1, saved)
    }

    /** Save to Nextcloud (as iOS): the video goes to the upload queue; the dialog says where. */
    @Test
    fun saveToNextcloud() {
        var uploads = 0
        show(FilmExportState.Done(File("Lisbon.mp4")), onSaveToNextcloud = { uploads++ })
        compose.onNodeWithText("Save to Nextcloud").performClick()
        assertEquals(1, uploads)
    }

    @Test
    fun uploading() {
        show(FilmExportState.Done(File("Lisbon.mp4"), uploadingTo = "/Photos"))
        compose.onNodeWithText("Save to Nextcloud").assertDoesNotExist()
        compose.onNode(isDialog()).captureRoboImage()
    }
}
