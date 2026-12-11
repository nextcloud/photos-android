/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.model.LibraryZoomLevel
import com.nextcloud.photos.core.testing.checkAccessibility
import com.nextcloud.photos.feature.library.zoom.ZoomPicker
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The zoom picker on a narrow phone (360 dp) in languages with long words and with large fonts (SPEC §6.4, §6.5).
 * There are no translations yet (they come from Transifex), so the words are passed in: the usual platform wording.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h200dp-xxhdpi")
class ZoomPickerScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun english() = capture(ENGLISH)

    @Test
    @Config(qualifiers = "+de")
    fun german() = capture(listOf("Jahre", "Monate", "Tage", "Alle Fotos"))

    @Test
    @Config(qualifiers = "+fr")
    fun french() = capture(listOf("Années", "Mois", "Jours", "Toutes les photos"))

    @Test
    @Config(qualifiers = "+ru")
    fun russian() = capture(listOf("Годы", "Месяцы", "Дни", "Все фото"))

    @Test
    @Config(qualifiers = "+pt-rBR")
    fun portugueseBrazil() = capture(listOf("Anos", "Meses", "Dias", "Todas as fotos"))

    @Test
    fun englishFontScale130() = capture(ENGLISH, fontScale = 1.3f)

    @Test
    fun englishFontScale200() = capture(ENGLISH, fontScale = 2.0f)

    @Test
    @Config(qualifiers = "+fr")
    fun frenchFontScale130() = capture(listOf("Années", "Mois", "Jours", "Toutes les photos"), fontScale = 1.3f)

    @Test
    @Config(qualifiers = "+de")
    fun germanFontScale200() = capture(listOf("Jahre", "Monate", "Tage", "Alle Fotos"), fontScale = 2.0f)

    private fun capture(words: List<String>, fontScale: Float = 1f) {
        RuntimeEnvironment.setFontScale(fontScale)
        compose.setContent {
            PhotosTheme {
                Box(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ZoomPicker(
                        level = LibraryZoomLevel.ALL,
                        onSelect = {},
                        labels = { words[it.ordinal] },
                    )
                }
            }
        }
        compose.onRoot().captureRoboImage()
        compose.checkAccessibility()
    }

    private companion object {
        val ENGLISH = listOf("Years", "Months", "Days", "All Photos")
    }
}
