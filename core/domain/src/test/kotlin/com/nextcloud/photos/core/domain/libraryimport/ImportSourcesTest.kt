/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.domain.libraryimport

import com.nextcloud.photos.core.model.MediaKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * The export readers (SPEC §7.18.9), with the fixtures and expectations of iOS `ImportSourceTests`,
 * `TakeoutSidecarTests` and `TakeoutPlanTests`: the formats as documented by real exports.
 */
class ImportSourcesTest {
    private val fixture = ImportFixture()

    @After
    fun tearDown() = fixture.remove()

    private fun ImportPlan.item(name: String) = items.firstOrNull { it.name == name }

    private fun find(media: String, sidecars: List<String>): String? =
        GoogleTakeoutSidecars.sidecar(media, GoogleTakeoutSidecars.index(sidecars))

    @Test
    fun matchesTheNamingSchemesOfTakeout() {
        assertEquals("IMG_1234.jpg.json", find("IMG_1234.jpg", listOf("IMG_1234.jpg.json")))
        assertEquals(
            "IMG_1234.jpg.supplemental-metadata.json",
            find("IMG_1234.jpg", listOf("IMG_1234.jpg.supplemental-metadata.json")),
        )
        assertEquals(
            "cut short",
            "IMG_1234.jpg.supplemental-me.json",
            find("IMG_1234.jpg", listOf("IMG_1234.jpg.supplemental-me.json")),
        )
        // Copies: the counter is behind the extension in the sidecar's name.
        val copies = listOf("IMG_1234.jpg.json", "IMG_1234.jpg(1).json")
        assertEquals("IMG_1234.jpg(1).json", find("IMG_1234(1).jpg", copies))
        assertEquals("IMG_1234.jpg.json", find("IMG_1234.jpg", copies))
        // Edited copies and Live Photo videos share the picture's sidecar.
        assertEquals("IMG_1234.jpg.json", find("IMG_1234-edited.jpg", listOf("IMG_1234.jpg.json")))
        assertEquals("IMG_1234.jpg.json", find("IMG_1234-bearbeitet.jpg", listOf("IMG_1234.jpg.json")))
        assertEquals("IMG_1234.HEIC.json", find("IMG_1234.MP4", listOf("IMG_1234.HEIC.json")))
        // Long names are truncated (here to 46 characters before ".json").
        val long = "PXL_20240501_123045123.LONG_EXPOSURE-02.ORIGINAL.jpg"
        assertEquals(long.take(46) + ".json", find(long, listOf(long.take(46) + ".json")))
        // Without the extension.
        assertEquals("IMG_1234.json", find("IMG_1234.jpg", listOf("IMG_1234.json")))
        assertNull(find("IMG_9999.jpg", listOf("IMG_1234.jpg.json")))
    }

    @Test
    fun readsTimePositionAndDescription() {
        val data = """
            {"title":"IMG_1.jpg","description":" Grandma's birthday ",
             "photoTakenTime":{"timestamp":"1561291200","formatted":"…"},
             "geoData":{"latitude":0.0,"longitude":0.0,"altitude":0.0},
             "geoDataExif":{"latitude":38.7169,"longitude":-9.1399,"altitude":12.5}}
        """.trimIndent().toByteArray()
        val metadata = GoogleTakeoutSidecars.parse(data)!!
        assertEquals(1_561_291_200L, metadata.takenAt)
        assertEquals("0/0 means no position; the EXIF copy is used", 38.7169, metadata.latitude!!, 0.0)
        assertEquals(-9.1399, metadata.longitude!!, 0.0)
        assertEquals(12.5, metadata.altitude!!, 0.0)
        assertEquals("Grandma's birthday", metadata.caption)

        assertNull(
            GoogleTakeoutSidecars.parse("""{"title":"x","geoData":{"latitude":0,"longitude":0}}""".toByteArray()),
        )
        assertNull(GoogleTakeoutSidecars.parse("""{"photoTakenTime":{"timestamp":"-5"}}""".toByteArray()))
        assertNull(GoogleTakeoutSidecars.parse("not json".toByteArray()))
        assertEquals(
            "Trip to Lisbon",
            GoogleTakeoutSidecars.albumTitle("""{"title":"Trip to Lisbon","date":{}}""".toByteArray()),
        )
        assertEquals(
            "older exports",
            "Trip",
            GoogleTakeoutSidecars.albumTitle("""{"albumData":{"title":"Trip"}}""".toByteArray()),
        )
        val favourite = GoogleTakeoutSidecars.parse("""{"favorited":true,"archived":true}""".toByteArray())!!
        assertTrue(favourite.favorite && favourite.hidden)
    }

    @Test
    fun buildsItemsAlbumsAndSkipsTrashAndCopies() {
        fixture.standardExport()
        val plan = fixture.plan(fixture.open(File(fixture.root, "Takeout")))

        assertEquals(
            listOf("no-sidecar.png", "IMG_0001.jpg", "IMG_0001(1).jpg", "VID_0002.mp4"),
            plan.items.map {
                it.name
            },
        )
        assertEquals(
            "the album's own title; year folders, the root and the trash are no albums",
            listOf("Lisbon / Porto"),
            plan.albums.map { it.title },
        )
        assertEquals("the album's copy is the year folder's file", 1, plan.duplicatesInExport)
        assertEquals(1, plan.skipped[ImportSkipReason.DELETED])
        assertEquals(1, plan.withoutDetails)
        val photo = plan.item("IMG_0001.jpg")!!
        assertEquals(listOf("Lisbon / Porto"), photo.albums)
        assertEquals(38.7, photo.metadata.latitude!!, 0.0)
        assertEquals("Google Photos/Photos from 2019/IMG_0001.jpg", photo.file.path)
        assertEquals(1_561_291_260L, plan.item("IMG_0001(1).jpg")?.takenAt)
        assertEquals(MediaKind.VIDEO, plan.item("VID_0002.mp4")?.kind)
        assertEquals("Beach", plan.item("VID_0002.mp4")?.metadata?.caption)
        assertTrue(plan.items.all { it.source == ImportSourceKind.GOOGLE_PHOTOS })

        // The same export gives the same key (resume), whether unpacked or zipped.
        val zip = fixture.zip(File(fixture.root.parentFile, "${fixture.root.name}.zip"))
        try {
            ExportFiles.open(listOf(ExportPick.Zip(FileSource(zip))), { error("no files") }).use { files ->
                val zipped = fixture.plan(files)
                assertEquals(plan.key, zipped.key)
                assertEquals(plan.items.map { it.name }, zipped.items.map { it.name })
                assertEquals("Beach", zipped.item("VID_0002.mp4")?.metadata?.caption)
            }
        } finally {
            zip.delete()
        }
    }

    @Test
    fun yearFoldersInOtherLanguages() {
        assertTrue(GoogleTakeoutExport.isYearFolder("Photos from 2019"))
        assertTrue(GoogleTakeoutExport.isYearFolder("Fotos von 2019"))
        assertTrue(GoogleTakeoutExport.isYearFolder("Photos de 2021"))
        assertFalse(GoogleTakeoutExport.isYearFolder("Trip 2019 Lisbon"))
        assertFalse(GoogleTakeoutExport.isYearFolder("Holidays"))
    }

    @Test
    fun readsApplesICloudPhotosExport() {
        fixture.iCloud()
        val plan = fixture.plan()

        assertTrue(plan.items.all { it.source == ImportSourceKind.ICLOUD_PHOTOS })
        assertEquals(7, plan.items.size)
        val first = plan.items.first { it.name == "IMG_0001.HEIC" && it.size == 1000L }
        // "Tuesday November 19,2024 8:31 AM GMT"
        assertEquals(1_732_005_060L, first.takenAt)
        assertEquals(TimeSource.CAPTURE_MINUTE, first.metadata.timeSource)
        assertTrue(first.metadata.favorite)
        assertTrue("the Favorites list is no album", first.albums.isEmpty())
        val other = plan.items.first { it.name == "IMG_0001.HEIC" && it.size == 1200L }
        assertEquals("its own part's row, not the first part's", 1_425_546_300L, other.takenAt)
        assertFalse(other.metadata.favorite)
        val hidden = plan.item("IMG_0002.JPG")!!
        assertTrue(hidden.metadata.hidden)
        assertEquals("album lists name files of other parts", listOf("Trip ✈️"), hidden.albums)
        assertEquals(
            "renamed Live Photo video",
            plan.item("IMG_0861.HEIC")?.takenAt,
            plan.item("IMG_0861-1.MOV")?.takenAt,
        )
        assertEquals(listOf("Family"), plan.item("07D058F8-0F82-45C1-BB5D-868D1.jpg")?.albums)
        assertEquals(listOf("Family", "Trip ✈️"), plan.albums.map { it.title }.sorted())
        assertEquals(1, plan.skipped[ImportSkipReason.DELETED])
        assertEquals(1, plan.skipped[ImportSkipReason.LISTED_WITHOUT_FILE])
        assertEquals(listOf("IMG_0999.HEIC"), plan.skippedExamples[ImportSkipReason.LISTED_WITHOUT_FILE])
        assertNull(plan.item("IMG_0004.HEIC"))
    }

    @Test
    fun readsAppleDatesAndCsvQuirks() {
        assertEquals(1_732_005_060L, AppleICloudExport.date("Tuesday November 19,2024 8:31 AM GMT"))
        assertEquals(1_732_048_260L, AppleICloudExport.date("Tuesday November 19, 2024 8:31 PM GMT"))
        assertEquals(1_732_005_060L, AppleICloudExport.date("Tuesday November 19,2024 8:31 AM GMT"))
        assertNull(AppleICloudExport.date("yesterday"))
        assertEquals(
            listOf(listOf("a", "b"), listOf("x, y", "say \"hi\""), listOf("multi\nline", "z")),
            Csv.parse("a,b\r\n\"x, y\",\"say \"\"hi\"\"\"\n\"multi\nline\",z"),
        )
        assertTrue(AppleICloudExport.isPartFolder("iCloud Photos Part 1 of 72"))
        assertTrue(AppleICloudExport.isPartFolder("iCloud Fotos Teil 1 von 37"))
        assertTrue(AppleICloudExport.isPartFolder("iCloud-bilder Del 1 av 6"))
        assertFalse(AppleICloudExport.isPartFolder("Holiday 2019"))
    }

    @Test
    fun readsFacebooksExport() {
        fixture.facebook()
        val plan = fixture.plan()

        assertEquals(
            "no video stills, no conversations",
            listOf("2_n.jpg", "3.mp4", "412_10160_n.jpg"),
            plan.items.map { it.name }.sorted(),
        )
        assertTrue(plan.items.all { it.source == ImportSourceKind.FACEBOOK })
        val album = plan.item("412_10160_n.jpg")!!
        assertEquals(listOf("Lake 2023"), album.albums)
        assertEquals("Meta's escaped UTF-8 is repaired", "Café am See", album.metadata.caption)
        assertEquals(1_693_560_000L, album.takenAt)
        assertEquals(TimeSource.CAPTURE, album.metadata.timeSource)
        assertEquals(47.36, album.metadata.latitude!!, 0.0)
        assertEquals(4032, album.metadata.originalWidth)
        assertEquals("the album's cover is the same photo, not a copy", 0, plan.duplicatesInExport)
        val post = plan.item("2_n.jpg")!!
        assertEquals("the post's text", "Sunset!", post.metadata.caption)
        assertEquals(1_700_000_000L, post.takenAt)
        assertEquals("Facebook's placeholder capture time is ignored", TimeSource.POSTED, post.metadata.timeSource)
        assertEquals("the post's check-in", 47.37, post.metadata.latitude!!, 0.0)
        val video = plan.item("3.mp4")!!
        assertEquals(MediaKind.VIDEO, video.kind)
        assertEquals("Clip", video.metadata.caption)
        assertEquals(listOf("Lake 2023"), plan.albums.map { it.title })
        assertEquals(1, plan.skipped[ImportSkipReason.MISSING_FILE])
        assertEquals(1, plan.skipped[ImportSkipReason.MESSAGES])
    }

    @Test
    fun readsFacebooksOlderLayoutBelowAPickedFolder() {
        fixture.write("facebook-frank/photos_and_videos/Trip_9/4.jpg", fixture.bytes(1, 100))
        fixture.write(
            "facebook-frank/photos_and_videos/album/0.json",
            """
            {"name":"MÃ¼nchen","photos":[{"uri":"photos_and_videos/Trip_9/4.jpg","creation_timestamp":1500000000,
              "media_metadata":{"photo_metadata":{"taken_timestamp":1499990000,"latitude":48.1,"longitude":11.5}}}]}
            """.trimIndent(),
        )
        val plan = fixture.plan(fixture.open(File(fixture.root, "facebook-frank")))
        val photo = plan.items.single()
        assertEquals(listOf("München"), photo.albums)
        assertEquals("the 2018–2019 flat photo_metadata", 1_499_990_000L, photo.takenAt)
        assertEquals(48.1, photo.metadata.latitude!!, 0.0)
    }

    @Test
    fun readsInstagramsExport() {
        fixture.instagram()
        val plan = fixture.plan()

        assertTrue(plan.items.all { it.source == ImportSourceKind.INSTAGRAM })
        assertEquals(
            listOf(
                "18007808255000483.jpg",
                "18017863637042829.webp",
                "18021506776827159.jpg",
                "a1.jpg",
                "p1.jpg",
                "s1.mp4",
            ),
            plan.items.map { it.name }.sorted(),
        )
        val first = plan.item("18021506776827159.jpg")!!
        assertEquals("the post's caption, repaired", "Set times — 6pm", first.metadata.caption)
        assertEquals(TimeSource.CAPTURE, first.metadata.timeSource)
        assertEquals(LocalDateTime.of(2023, 10, 7, 16, 52, 20).toEpochSecond(ZoneOffset.UTC), first.takenAt)
        assertEquals("exif_data elements are merged", -32.9067, first.metadata.latitude!!, 0.0)
        assertEquals(151.7478, first.metadata.longitude!!, 0.0)
        val second = plan.item("18007808255000483.jpg")!!
        assertEquals("Set times — 6pm", second.metadata.caption)
        assertEquals(TimeSource.POSTED, second.metadata.timeSource)
        assertEquals(1_697_847_664L, second.takenAt)
        assertEquals("a single photo's own caption", "Café 😊", plan.item("18017863637042829.webp")?.metadata?.caption)
        assertEquals(listOf(InstagramExport.STORIES_ALBUM), plan.item("s1.mp4")?.albums)
        assertEquals(listOf(InstagramExport.PROFILE_ALBUM), plan.item("p1.jpg")?.albums)
        assertEquals("archived posts go to the archive", true, plan.item("a1.jpg")?.metadata?.hidden)
        assertEquals(1, plan.skipped[ImportSkipReason.DELETED])
        assertEquals(1, plan.skipped[ImportSkipReason.MESSAGES])
    }

    @Test
    fun readsInstagramsOldestExport() {
        fixture.write("frank_20190101/photos/201811/abc.jpg", fixture.bytes(1, 100))
        fixture.write("frank_20190101/stories/201812/def.mp4", fixture.bytes(2, 200))
        fixture.write(
            "frank_20190101/media.json",
            """
            {"photos":[{"caption":"First!","taken_at":"2018-11-05T20:19:29","path":"photos/201811/abc.jpg"}],
             "stories":[{"caption":"","taken_at":"2018-12-01T10:00:00+00:00","path":"stories/201812/def.mp4"}],
             "videos":[],"profile":[]}
            """.trimIndent(),
        )
        val plan = fixture.plan()
        assertEquals(2, plan.items.size)
        assertTrue(plan.items.all { it.source == ImportSourceKind.INSTAGRAM })
        assertEquals("First!", plan.item("abc.jpg")?.metadata?.caption)
        assertEquals(1_541_449_169L, plan.item("abc.jpg")?.takenAt)
        assertEquals(listOf(InstagramExport.STORIES_ALBUM), plan.item("def.mp4")?.albums)
    }

    @Test
    fun exportsOfSeveralServicesChosenTogetherStayApart() {
        fixture.standardExport()
        fixture.iCloud()
        fixture.instagram(root = "")
        fixture.write("Scans/scan.png", fixture.bytes(1, 50))
        fixture.write("Scans/notes.docx", fixture.bytes(1, 50))
        val plan = fixture.plan()
        val bySource = plan.items.groupingBy { it.source }.eachCount()
        assertEquals(4, bySource[ImportSourceKind.GOOGLE_PHOTOS])
        assertEquals(7, bySource[ImportSourceKind.ICLOUD_PHOTOS])
        assertEquals(6, bySource[ImportSourceKind.INSTAGRAM])
        assertEquals(1, bySource[ImportSourceKind.FILES])
        assertEquals(1, plan.skipped[ImportSkipReason.UNSUPPORTED_TYPE])
    }

    @Test
    fun theSamePhotoInTwoExportsIsImportedOnce() {
        // Google keeps the original: the same bytes as Apple's, with a sidecar to the second.
        fixture.write("Takeout/Google Photos/Photos from 2024/IMG_0001.HEIC", fixture.bytes(1, 1000))
        fixture.sidecar(
            "Takeout/Google Photos/Photos from 2024/IMG_0001.HEIC.json",
            1_732_005_085,
            description = "Lake",
        )
        fixture.write("Takeout/Google Photos/Lake/IMG_0001.HEIC", fixture.bytes(1, 1000))
        fixture.sidecar("Takeout/Google Photos/Lake/IMG_0001.HEIC.json", 1_732_005_085)
        fixture.iCloud()
        val plan = fixture.plan()
        val copies = plan.items.filter { it.name == "IMG_0001.HEIC" && it.size == 1000L }
        assertEquals(1, copies.size)
        val kept = copies.single()
        assertEquals("the capture time to the second wins", ImportSourceKind.GOOGLE_PHOTOS, kept.source)
        assertEquals(setOf(ImportSourceKind.ICLOUD_PHOTOS), kept.alsoIn)
        assertTrue("Apple's favourite", kept.metadata.favorite)
        assertEquals("Lake", kept.metadata.caption)
        assertEquals(listOf("Lake"), kept.albums)
        assertEquals(1, plan.duplicatesAcrossSources)
        assertEquals(1, plan.duplicatesInExport)
    }

    @Test
    fun repairsMetasEscapedText() {
        assertEquals("Café", MetaExport.fixText("CafÃ©"))
        assertEquals("😊", MetaExport.fixText("ð\u009f\u0098\u008a"))
        assertEquals("real Latin-1 text that is no UTF-8 stays", "Café", MetaExport.fixText("Café"))
        assertEquals("Grüße 😊", MetaExport.fixText("Grüße 😊"))
        assertNull(MetaExport.timestamp(kotlinx.serialization.json.JsonPrimitive(-62_169_958_800L), ImportFixture.NOW))
    }

    @Test
    fun foldersForSourcesYearsAndTheArchive() {
        val options = ImportOptions(destination = "/Photos/")
        val file = ExportFile("a.jpg", 1)
        val item = ImportItem(
            file,
            "a.jpg",
            1,
            MediaKind.IMAGE,
            ImportSourceKind.ICLOUD_PHOTOS,
            ImportMetadata(takenAt = 1_717_765_920, hidden = true),
        )
        assertEquals("/.archive/Photos/iCloud Photos/2024", options.folder(item, ZoneOffset.UTC))
        assertEquals(
            "/Imported",
            ImportOptions(
                "/",
                yearSubfolders = false,
            ).folder(item.copy(source = ImportSourceKind.FILES).copy(metadata = ImportMetadata())),
        )
        assertEquals("Lisbon - Porto", ImportOptions.albumName("Lisbon / Porto"))
        assertEquals("Imported", ImportOptions.albumName("  "))
    }

    @Test
    fun zipsInsideZipPartsAreReadOneLevelDeep() {
        val inner = ImportFixture()
        try {
            inner.write("Family/07D058F8.jpg", inner.bytes(7, 700))
            fixture.write("iCloud Photos Part 1 of 1/Photos/IMG_0001.HEIC", fixture.bytes(1, 100))
            inner.zip(File(fixture.root, "iCloud Photos Part 1 of 1/iCloud Shared Albums.zip"))
            val outer = File(fixture.root.parentFile, "${fixture.root.name}-outer.zip")
            fixture.zip(outer)
            val scratch = File(fixture.root.parentFile, "${fixture.root.name}-scratch")
            try {
                ExportFiles.open(listOf(ExportPick.Zip(FileSource(outer))), {
                    error("no files")
                }, scratch).use { files ->
                    assertTrue(files.files.any { it.path == "iCloud Photos Part 1 of 1/Family/07D058F8.jpg" })
                    assertNotNull(files.unpackedDirectory)
                }
                assertTrue("removed on close", scratch.listFiles().isNullOrEmpty())
            } finally {
                outer.delete()
                scratch.deleteRecursively()
            }
        } finally {
            inner.remove()
        }
    }
}
