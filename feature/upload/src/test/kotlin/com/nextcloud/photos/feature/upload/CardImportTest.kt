/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.cardimport.CardGroup
import com.nextcloud.photos.core.domain.cardimport.CardItem
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId

/** Import from a camera or card (SPEC §7.18.9): the sheet's rules and its screenshots. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class CardImportTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun item(name: String, at: Long) =
        CardItem("card/DCIM/100CANON/$name", name, "DCIM/100CANON", 1000, at, CardItem.kindOf(name))

    private val items = listOf(
        item("IMG_0001.JPG", 1_700_000_000),
        item("IMG_0001.CR3", 1_700_000_000),
        item("IMG_0002.JPG", 1_700_000_100),
        item("MVI_0003.MP4", 1_700_000_200),
        item("IMG_0004.CR3", 1_700_000_300),
    ) + (5..16).map { item("IMG_%04d.JPG".format(it), 1_700_000_000L + it * 100) }

    private val state = CardImportState(
        name = "EOS_DIGITAL",
        scanning = false,
        groups = CardGroup.groups(items),
        onServer = setOf("card/DCIM/100CANON/IMG_0002.JPG", "card/DCIM/100CANON/IMG_0001.JPG"),
    )

    @Test
    fun newOnlyLeavesOutWhatIsOnTheServer() {
        assertEquals(15, state.shown.size)
        // The shot of which only the RAW is missing imports the RAW.
        val pair = state.chosen.single { it.leader.stem == "IMG_0001" }
        assertEquals(listOf("IMG_0001.CR3"), pair.items.map { it.name })
        assertEquals(15, state.chosenFiles)
        val all = state.copy(newOnly = false)
        assertEquals(16, all.shown.size)
        assertEquals(17, all.chosenFiles)
        val fewer = state.copy(deselected = setOf(state.shown.first().id))
        assertEquals(14, fewer.chosenFiles)
        assertTrue(state.canImport)
        assertFalse(state.copy(checking = true).canImport)
        assertEquals("/Photos/2023/2023-11-14", state.sampleFolder(ZoneId.of("UTC")))
    }

    @Test
    fun exifTimesAreReadInTheCamerasZone() {
        assertEquals(
            1_700_000_000L,
            DocumentTreeCardSource.captureTime("2023:11:14 22:13:20", null, ZoneId.of("UTC")),
        )
        assertEquals(
            1_700_000_000L,
            DocumentTreeCardSource.captureTime("2023:11:15 00:13:20", "+02:00", ZoneId.of("UTC")),
        )
        assertEquals(null, DocumentTreeCardSource.captureTime("0000:00:00 00:00:00", null))
        assertEquals(null, DocumentTreeCardSource.captureTime(null, null))
    }

    @Test
    fun sheet() = capture { CardImportSheet(state, CardImportActions()) }

    @Test
    @Config(qualifiers = "+night")
    fun sheetDark() = capture(darkTheme = true) { CardImportSheet(state, CardImportActions()) }

    @Test
    fun reading() = capture { CardImportSheet(CardImportState(found = 42), CardImportActions()) }

    @Test
    fun nothingNew() = capture {
        CardImportSheet(state.copy(onServer = items.map { it.id }.toSet()), CardImportActions())
    }

    private fun capture(darkTheme: Boolean = false, content: @Composable () -> Unit) {
        composeRule.setContent { PhotosTheme(darkTheme = darkTheme) { Surface { content() } } }
        composeRule.onRoot().captureRoboImage()
        composeRule.checkAccessibility()
    }
}
