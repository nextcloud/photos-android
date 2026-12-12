/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import android.content.Context
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.nextcloud.photos.core.data.upload.LibraryImportProgress
import com.nextcloud.photos.core.designsystem.PhotosTheme
import com.nextcloud.photos.core.domain.libraryimport.ExportFile
import com.nextcloud.photos.core.domain.libraryimport.ImportAlbum
import com.nextcloud.photos.core.domain.libraryimport.ImportItem
import com.nextcloud.photos.core.domain.libraryimport.ImportMetadata
import com.nextcloud.photos.core.domain.libraryimport.ImportOptions
import com.nextcloud.photos.core.domain.libraryimport.ImportPlan
import com.nextcloud.photos.core.domain.libraryimport.ImportSkipReason
import com.nextcloud.photos.core.domain.libraryimport.ImportSourceKind
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.testing.checkAccessibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale

/** Import from other services (SPEC §7.18.9): the sheet's states and their screenshots. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class LibraryImportTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun item(name: String, source: ImportSourceKind, at: Long, kind: MediaKind = MediaKind.IMAGE) =
        ImportItem(ExportFile(name, SIZE), name, SIZE, kind, source, ImportMetadata(takenAt = at))

    private val plan = ImportPlan(
        items = (0 until 40).map { item("IMG_$it.jpg", ImportSourceKind.GOOGLE_PHOTOS, YEAR_2014 + it * YEAR) } +
            (0 until 12).map { item("IMG_E$it.HEIC", ImportSourceKind.ICLOUD_PHOTOS, YEAR_2014 + it * DAY) } +
            item("clip.mp4", ImportSourceKind.INSTAGRAM, YEAR_2014, MediaKind.VIDEO),
        albums = listOf(
            ImportAlbum("Lisbon / Porto", ImportSourceKind.GOOGLE_PHOTOS),
            ImportAlbum("Family", ImportSourceKind.ICLOUD_PHOTOS),
        ),
        skipped = mapOf(ImportSkipReason.DELETED to 3, ImportSkipReason.LISTED_WITHOUT_FILE to 1),
        skippedExamples = mapOf(
            ImportSkipReason.DELETED to listOf("IMG_0004.HEIC", "old.jpg"),
            ImportSkipReason.LISTED_WITHOUT_FILE to listOf("IMG_0999.HEIC"),
        ),
        duplicatesInExport = 2,
    )
    private val ready = LibraryImportState.Ready(plan, ImportOptions("/Photos"))
    private val finished = LibraryImportProgress(
        plan,
        phase = LibraryImportProgress.Phase.FINISHED,
        processed = 53,
        queued = 41,
        duplicates = 12,
        favorites = 4,
        captions = 7,
        metadataAdded = 1,
        archived = 2,
        albums = 2,
    )

    @Test
    fun whatCountsAsLost() {
        assertFalse("listed without file", finished.nothingLost)
        val clean = finished.copy(plan = plan.copy(skipped = mapOf(ImportSkipReason.DELETED to 3)))
        assertTrue("deleted photos are left out on purpose", clean.nothingLost)
        assertFalse("not yet handled", clean.copy(processed = 50).nothingLost)
        assertFalse(ready.copy(options = ImportOptions(" ")).canImport)
        assertTrue(ready.canImport)
    }

    /** The plain-text report (as photos-apple `ImportSourcesTests`): headline, counts, left out with examples. */
    @Test
    fun reportText() {
        val resources = ApplicationProvider.getApplicationContext<Context>().resources
        val date = ZonedDateTime.of(2026, 12, 12, 18, 30, 0, 0, ZoneOffset.UTC)
        val stopped = finished.copy(processed = 52).failing("broken.jpg", "unreadable")
        val text = ImportReport.text(resources, stopped, "/Photos", date, Locale.US)
        val lines = text.lines()
        assertEquals("Nextcloud Photos import report", lines[0])
        assertTrue(lines[1], lines[1].startsWith("December 12, 2026"))
        assertEquals("53 photos and videos · 2 albums · from 2014 to 2024", lines[3])
        assertEquals("3 items were not imported (see below).", lines[4])
        assertTrue(
            text.contains("Uploaded: 41\nAlready on your Nextcloud: 12\nCopies in the exports, imported once: 2\n"),
        )
        assertTrue(text.contains("Destination: /Photos\n"))
        assertTrue(text.contains("Sources\n- Google Photos: 40\n- iCloud Photos: 12\n- Instagram: 1\n"))
        assertTrue(text.contains("- Deleted in the service: 3\n    IMG_0004.HEIC\n    old.jpg\n"))
        assertTrue(text.contains("Not imported\n- Not reached yet"))
        assertTrue(text.endsWith("- broken.jpg: unreadable\n"))
        val clean = finished.copy(plan = plan.copy(skipped = mapOf(ImportSkipReason.DELETED to 3)))
        val one = ImportReport.text(resources, clean, "/Photos", date, Locale.US)
        assertTrue(one.contains("\nNothing lost.\n"))
        assertFalse(one.contains("Not imported"))
    }

    @Test
    fun start() = capture { LibraryImportSheet(LibraryImportState.Start(), LibraryImportActions()) }

    @Test
    @Config(qualifiers = "+night")
    fun startDark() = capture(darkTheme = true) {
        LibraryImportSheet(LibraryImportState.Start(failed = true), LibraryImportActions())
    }

    @Test
    fun reading() = capture { LibraryImportSheet(LibraryImportState.Reading(1234), LibraryImportActions()) }

    @Test
    fun plan() = capture { LibraryImportSheet(ready, LibraryImportActions()) }

    @Test
    @Config(qualifiers = "+night")
    fun planDark() = capture(darkTheme = true) { LibraryImportSheet(ready, LibraryImportActions()) }

    @Test
    fun running() = capture {
        val running =
            LibraryImportProgress(plan, processed = 20, queued = 15, duplicates = 5, currentName = "IMG_19.jpg")
        LibraryImportSheet(LibraryImportState.Importing(running), LibraryImportActions())
    }

    @Test
    fun welcomeHome() = capture { LibraryImportSheet(LibraryImportState.Importing(finished), LibraryImportActions()) }

    @Test
    @Config(qualifiers = "+night")
    fun welcomeHomeDark() = capture(darkTheme = true) {
        LibraryImportSheet(LibraryImportState.Importing(finished), LibraryImportActions())
    }

    /** Tall enough for the report's button under the counts. */
    @Test
    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    fun welcomeHomeWithReport() = capture {
        val report = finished.copy(report = File("Import report 2026-12-12 18.30.txt"), destination = "/Photos")
        LibraryImportSheet(LibraryImportState.Importing(report), LibraryImportActions())
    }

    @Test
    fun stopped() = capture {
        val stopped = finished.copy(
            phase = LibraryImportProgress.Phase.STOPPED,
            stopReason = LibraryImportProgress.StopReason.OFFLINE,
            processed = 20,
        )
        LibraryImportSheet(LibraryImportState.Importing(stopped), LibraryImportActions())
    }

    private fun capture(darkTheme: Boolean = false, content: @Composable () -> Unit) {
        composeRule.setContent { PhotosTheme(darkTheme = darkTheme) { Surface { content() } } }
        composeRule.onRoot().captureRoboImage()
        composeRule.checkAccessibility()
    }

    private companion object {
        const val SIZE = 1000L
        const val DAY = 86_400L
        const val YEAR = 365 * DAY / 4
        const val YEAR_2014 = 1_400_000_000L
    }
}
