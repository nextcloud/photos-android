/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
// Exports as the services write them, with their long lines.
@file:Suppress("MaxLineLength", "NestedBlockDepth")

package com.nextcloud.photos.core.domain.libraryimport

import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.time.ZoneOffset
import java.util.zip.CRC32
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry as JavaZipEntry

/** Builds small exports on disk for the tests (as iOS `TakeoutFixture` and `ImportFixtures`). */
class ImportFixture {
    val root: File = Files.createTempDirectory("takeout-test-").toFile()

    fun remove() {
        root.deleteRecursively()
    }

    fun write(path: String, content: ByteArray): File {
        val file = File(root, path)
        file.parentFile.mkdirs()
        file.writeBytes(content)
        return file
    }

    fun write(path: String, text: String): File = write(path, text.toByteArray())

    fun bytes(value: Int, count: Int) = ByteArray(count) { value.toByte() }

    fun sidecar(path: String, time: Long, latitude: Double = 0.0, description: String = "") {
        val longitude = if (latitude == 0.0) 0.0 else 10.5
        write(
            path,
            """{"photoTakenTime":{"timestamp":"$time"},"geoData":{"latitude":$latitude,"longitude":$longitude},
               "description":"$description"}""",
        )
    }

    /** A small export: a year folder, an album holding a copy of one of its photos, a copy with a counter, the trash. */
    fun standardExport() {
        val photos = "Takeout/Google Photos"
        write("$photos/Photos from 2019/IMG_0001.jpg", bytes(1, 1000))
        sidecar("$photos/Photos from 2019/IMG_0001.jpg.supplemental-metadata.json", 1_561_291_200, latitude = 38.7)
        write("$photos/Photos from 2019/IMG_0001(1).jpg", bytes(2, 1200))
        sidecar("$photos/Photos from 2019/IMG_0001.jpg.supplemental-metadata(1).json", 1_561_291_260)
        write("$photos/Photos from 2020/VID_0002.mp4", bytes(3, 3000))
        sidecar("$photos/Photos from 2020/VID_0002.mp4.json", 1_590_000_000, description = "Beach")
        write("$photos/Photos from 2020/no-sidecar.png", bytes(4, 500))
        write("$photos/Trip to Lisbon/IMG_0001.jpg", bytes(1, 1000))
        sidecar("$photos/Trip to Lisbon/IMG_0001.jpg.supplemental-metadata.json", 1_561_291_200, latitude = 38.7)
        write("$photos/Trip to Lisbon/metadata.json", """{"title":"Lisbon / Porto"}""")
        write("$photos/Trash/deleted.jpg", bytes(5, 100))
        write("$photos/print-subscriptions.json", "{}")
        write("archive_browser.html", "<html></html>")
    }

    /**
     * Apple: two parts, details per part, a deleted photo, a photo listed without its file (Advanced Data
     * Protection), a Live Photo video renamed for a clash, album lists in the last part, a shared album.
     */
    fun iCloud() {
        val part1 = "iCloud Photos Part 1 of 2"
        val part2 = "iCloud Photos Part 2 of 2"
        write("$part1/Photos/IMG_0001.HEIC", bytes(1, 1000))
        write("$part1/Photos/IMG_0002.JPG", bytes(2, 1100))
        write("$part1/Photos/IMG_0003.MOV", bytes(3, 3000))
        write("$part1/Photos/IMG_0861.HEIC", bytes(4, 900))
        write("$part1/Photos/IMG_0861-1.MOV", bytes(5, 2000))
        write(
            "$part1/Photos/Photo Details.csv",
            """
            imgName,fileChecksum,favorite,hidden,deleted,originalCreationDate,viewCount,importDate
            IMG_0001.HEIC,AaLN71BK/IQ7+GPvj62bFnuAJotI,yes,no,no,"Tuesday November 19,2024 8:31 AM GMT",0,"Tuesday November 19,2024 8:31 AM GMT"
            IMG_0002.JPG,AXWXC0XOUPQt5Gsk/6Jb93Avjm3b,no,yes,no,"Friday June 7,2024 1:12 PM GMT",6,"Friday June 7,2024 1:12 PM GMT"
            IMG_0003.MOV,AQ,no,no,no,"Saturday January 2,2021 3:54 PM GMT",0,"Saturday January 2,2021 3:54 PM GMT"
            IMG_0861.HEIC,AQ,no,no,no,"Monday September 26,2022 6:48 PM GMT",0,"Monday September 26,2022 6:48 PM GMT"
            IMG_0861.MOV,AQ,no,no,no,"Monday September 26,2022 6:48 PM GMT",0,"Monday September 26,2022 6:48 PM GMT"
            IMG_0004.HEIC,AQ,no,no,yes,"Monday September 26,2022 6:50 PM GMT",0,"Monday September 26,2022 6:50 PM GMT"
            IMG_0999.HEIC,AQ,no,no,no,"Monday September 26,2022 6:52 PM GMT",0,"Monday September 26,2022 6:52 PM GMT"

            """.trimIndent(),
        )
        write("$part1/Recently Deleted/IMG_0004.HEIC", bytes(6, 800))
        write(
            "$part1/iCloud Shared Albums/iCloud Shared Albums/My Albums/Family/07D058F8-0F82-45C1-BB5D-868D1.jpg",
            bytes(7, 700),
        )
        // The camera's counter repeats: another IMG_0001 in the second part, with its own row.
        write("$part2/Photos/IMG_0001.HEIC", bytes(8, 1200))
        write(
            "$part2/Photos/Photo Details-1.csv",
            """
            imgName,fileChecksum,favorite,hidden,deleted,originalCreationDate,viewCount,importDate
            IMG_0001.HEIC,AQ,no,no,no,"Thursday March 5,2015 9:05 AM GMT",0,"Thursday March 5,2015 9:05 AM GMT"

            """.trimIndent(),
        )
        write("$part2/Albums/Trip ✈️.csv", "Images\nIMG_0002.JPG\n")
        write("$part2/Albums/Favorites.csv", "Images\nIMG_0001.HEIC\n")
        write("$part2/Memories/1 June 2020.csv", "Images\nIMG_0003.MOV\n")
    }

    /**
     * Facebook 2024–2026: an album (with its cover), a post with a photo, its text and check-in, a missing photo, a
     * video with its still, a conversation, the trash index (no media).
     */
    fun facebook() {
        val posts = "your_facebook_activity/posts"
        write("$posts/media/Lake2023_10160123/412_10160_n.jpg", bytes(1, 900))
        write("$posts/media/your_posts/2_n.jpg", bytes(2, 600))
        write("$posts/media/videos/3.mp4", bytes(3, 4000))
        write("$posts/media/videos/thumb_3.jpg", bytes(4, 100))
        write(
            "$posts/album/0.json",
            """
            {"name":"Lake 2023","photos":[{"uri":"your_facebook_activity/posts/media/Lake2023_10160123/412_10160_n.jpg","creation_timestamp":1693574400,
              "media_metadata":{"photo_metadata":{"exif_data":[{"taken_timestamp":1693560000,"latitude":47.36,"longitude":8.54,"camera_make":"Apple","original_width":4032,"original_height":3024}]}},
              "title":"Lake 2023","description":"CafÃ© am See"}],
             "cover_photo":{"uri":"your_facebook_activity/posts/media/Lake2023_10160123/412_10160_n.jpg","creation_timestamp":1693574400},
             "last_modified_timestamp":1693600000,"description":""}
            """.trimIndent(),
        )
        write(
            "$posts/your_posts__check_ins__photos_and_videos_1.json",
            """
            [{"timestamp":1700000000,"data":[{"post":"Sunset!"}],"attachments":[{"data":[
                {"media":{"uri":"your_facebook_activity/posts/media/your_posts/2_n.jpg","creation_timestamp":1700000000,"media_metadata":{"photo_metadata":{"exif_data":[{"upload_ip":"1.2.3.4","taken_timestamp":-62169958800}]}}}},
                {"place":{"name":"Zurich","coordinate":{"latitude":47.37,"longitude":8.54}}}]}]},
             {"timestamp":1700000100,"attachments":[{"data":[{"media":{"uri":"your_facebook_activity/posts/media/your_posts/missing.jpg","creation_timestamp":1700000100}}]}]},
             {"timestamp":1700000200,"data":[{"post":"Just text"}]}]
            """.trimIndent(),
        )
        write(
            "$posts/your_videos.json",
            """
            {"videos_v2":[{"uri":"your_facebook_activity/posts/media/videos/3.mp4","creation_timestamp":1700001000,"description":"Clip",
              "thumbnail":{"uri":"your_facebook_activity/posts/media/videos/thumb_3.jpg"},
              "media_metadata":{"video_metadata":{"exif_data":[{"upload_ip":"1.2.3.4","upload_timestamp":1700001000}]}}}]}
            """.trimIndent(),
        )
        write("$posts/trash.json", """[{"timestamp":1700000300,"label_values":[{"label":"x"}],"fbid":"1"}]""")
        write("your_facebook_activity/messages/inbox/anna_123/photos/9.jpg", bytes(9, 300))
        write(
            "your_facebook_activity/messages/inbox/anna_123/message_1.json",
            """{"messages":[{"photos":[{"uri":"your_facebook_activity/messages/inbox/anna_123/photos/9.jpg","creation_timestamp":1}]}]}""",
        )
    }

    /**
     * Instagram 2025–2026: a post with two photos (caption on the post), a single WebP post (caption on the photo), a
     * story, a profile picture, an archived post, a recently deleted one, a conversation; media at the root next to
     * `your_instagram_activity`.
     */
    fun instagram(root: String = "instagram-frank-2026-11-20") {
        val prefix = if (root.isEmpty()) "" else "$root/"
        val index = "${prefix}your_instagram_activity/media"
        write("${prefix}media/posts/202310/18021506776827159.jpg", bytes(1, 500))
        write("${prefix}media/posts/202310/18007808255000483.jpg", bytes(2, 510))
        write("${prefix}media/posts/202401/18017863637042829.webp", bytes(3, 520))
        write("${prefix}media/stories/202401/s1.mp4", bytes(4, 2000))
        write("${prefix}media/other/p1.jpg", bytes(5, 300))
        write("${prefix}media/archived_posts/202301/a1.jpg", bytes(6, 310))
        write("${prefix}media/recently_deleted/202401/d1.jpg", bytes(7, 320))
        write("${prefix}your_instagram_activity/messages/inbox/bob_1/photos/m1.jpg", bytes(8, 330))
        write(
            "$index/posts_1.json",
            """
            [{"media":[{"uri":"media/posts/202310/18021506776827159.jpg","creation_timestamp":1697847664,"media_metadata":{"photo_metadata":{"exif_data":[{"latitude":-32.9067,"longitude":151.7478},{"date_time_original":"2023:10:07 16:52:20","source_type":"library"}]}},"title":"","cross_post_source":{"source_app":"FB"}},
                       {"uri":"media/posts/202310/18007808255000483.jpg","creation_timestamp":1697847664,"media_metadata":{"camera_metadata":{"has_camera_metadata":false}},"title":""}],
              "title":"Set times â\u0080\u0094 6pm","creation_timestamp":1697847665},
             {"media":[{"uri":"media/posts/202401/18017863637042829.webp","creation_timestamp":1704100000,"media_metadata":{},"title":"CafÃ© ð\u009f\u0098\u008a"}]}]
            """.trimIndent(),
        )
        write(
            "$index/stories.json",
            """{"ig_stories":[{"uri":"media/stories/202401/s1.mp4","creation_timestamp":1704200000,"title":""}]}""",
        )
        write(
            "$index/profile_photos.json",
            """{"ig_profile_picture":[{"uri":"media/other/p1.jpg","creation_timestamp":1600000000,"title":""}]}""",
        )
        write(
            "$index/archived_posts.json",
            """{"ig_archived_post_media":[{"media":[{"uri":"media/archived_posts/202301/a1.jpg","creation_timestamp":1672600000,"title":"old"}]}]}""",
        )
        write(
            "$index/recently_deleted_content.json",
            """{"ig_recently_deleted_media":[{"media":[{"uri":"media/recently_deleted/202401/d1.jpg","creation_timestamp":1704300000,"title":""}]}]}""",
        )
    }

    /** What the user picked: [folder] (the fixture's root by default) as an unpacked export. */
    fun open(folder: File = root, scratch: File? = null): ExportFiles = ExportFiles.open(
        listOf(pick(folder)),
        storage = { FileInputStream(it) },
        scratch = scratch,
    )

    fun pick(folder: File): ExportPick.Folder {
        val listed = folder.walk()
            .filter { it.isFile && !it.name.startsWith(".") }
            .map { ExportPick.Listed(it.relativeTo(folder).invariantSeparatorsPath, it.length(), it.path) }
            .toList()
        return ExportPick.Folder(folder.name, listed) { FileSource(File(it.location)) }
    }

    fun plan(files: ExportFiles = open()): ImportPlan = ImportPlanner.plan(files, ZoneOffset.UTC, NOW)

    /** Packs the fixture's files into a ZIP (deflated, or [stored]). */
    fun zip(target: File, stored: Boolean = false, folder: File = root): File {
        ZipOutputStream(target.outputStream()).use { zip ->
            folder.walk().filter { it.isFile }.forEach { file ->
                val bytes = file.readBytes()
                val entry = JavaZipEntry(file.relativeTo(folder).invariantSeparatorsPath)
                if (stored) {
                    entry.method = JavaZipEntry.STORED
                    entry.size = bytes.size.toLong()
                    entry.crc = CRC32().apply { update(bytes) }.value
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return target
    }

    companion object {
        /** "Now" for the tests (2026-11-25). */
        const val NOW = 1_795_000_000L
    }
}
