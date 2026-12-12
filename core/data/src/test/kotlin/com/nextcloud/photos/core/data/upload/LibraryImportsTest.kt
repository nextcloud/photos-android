/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.upload

import android.content.Context
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.organize.MetadataEditorTest
import com.nextcloud.photos.core.database.uploads.UploadsDatabase
import com.nextcloud.photos.core.domain.libraryimport.ExportFiles
import com.nextcloud.photos.core.domain.libraryimport.ExportPick
import com.nextcloud.photos.core.domain.libraryimport.FileSource
import com.nextcloud.photos.core.domain.libraryimport.ImportOptions
import com.nextcloud.photos.core.domain.libraryimport.ImportPlanner
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.model.ServerMediaFile
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.backup.BackupLookupService
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeFileOperations
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.io.FileInputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Library imports into the upload queue (SPEC §7.18.9, as iOS `ImportRunTests`). */
@RunWith(AndroidJUnit4::class)
class LibraryImportsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val accounts = FakeAccountRepository()
    private val files = FakeFileOperations()
    private val albumNames = mutableMapOf<String, Long>()
    private val albumAdds = mutableListOf<Pair<Long, String>>()
    private var candidates = listOf<ServerMediaFile>()
    private val reported = mutableListOf<LibraryImportProgress>()
    private lateinit var database: UploadsDatabase
    private lateinit var queue: UploadQueue
    private lateinit var imports: LibraryImports
    private lateinit var account: Account

    private val lookup = object : BackupLookupService {
        override suspend fun folder(credentials: ClientCredentials, folder: String): List<ServerMediaFile>? = null

        override suspend fun byTime(credentials: ClientCredentials, from: Long, to: Long) = candidates.filter {
            (it.originalDateTime ?: 0) in from..to
        }
    }

    private val albums = object : ImportAlbums {
        override suspend fun ownAlbumNamed(account: AccountId, name: String): Long =
            albumNames.getOrPut(name) { albumNames.size + 1L }

        override suspend fun addUploaded(account: AccountId, albumId: Long, file: UploadedMedia) {
            albumAdds += albumId to file.path
        }
    }

    private val features = object : ServerFeaturesRepository {
        override fun observe(id: AccountId): Flow<ServerFeatures?> = flowOf(ServerFeatures("33.0.0"))

        override suspend fun refresh(account: Account, force: Boolean) = error("not used")
    }

    @Before
    fun setUp() = runTest {
        database = Room.inMemoryDatabaseBuilder(context, UploadsDatabase::class.java).allowMainThreadQueries().build()
        val sources = ContentResolverUploadSources(context)
        val clock = Clock.fixed(Instant.parse("2026-12-10T10:00:00Z"), ZoneOffset.UTC)
        queue = UploadQueue(database.uploadDao(), sources, {}, features, UploadCancellations(), clock)
        imports = LibraryImports(
            queue,
            lookup,
            AccountCredentialsProvider(accounts),
            AccountStorage(context),
            sources,
            albums,
            files,
            { _, progress, _ ->
                reported += progress
                null
            },
        )
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
    }

    @After
    fun tearDown() = database.close()

    private fun write(path: String, bytes: ByteArray) =
        File(folder.root, path).apply { parentFile.mkdirs() }.writeBytes(bytes)

    private fun facebookAndApple() {
        write("export/your_facebook_activity/posts/media/Lake/fb.jpg", MetadataEditorTest.JPEG)
        write(
            "export/your_facebook_activity/posts/album/0.json",
            """
            {"name":"Lake 2023","photos":[{"uri":"your_facebook_activity/posts/media/Lake/fb.jpg",
              "creation_timestamp":1693574400,"description":"CafÃ© am See",
              "media_metadata":{"photo_metadata":{"exif_data":[
                {"taken_timestamp":1693560000,"latitude":47.36,"longitude":8.54}]}}}]}
            """.trimIndent().toByteArray(),
        )
        val part = "export/iCloud Photos Part 1 of 1/Photos"
        write("$part/IMG_0001.HEIC", ByteArray(1000) { 1 })
        write("$part/IMG_0002.HEIC", ByteArray(1100) { 2 })
        write(
            "$part/Photo Details.csv",
            """
            imgName,fileChecksum,favorite,hidden,deleted,originalCreationDate,viewCount,importDate
            IMG_0001.HEIC,AQ,yes,no,no,"Tuesday November 19,2024 8:31 AM GMT",0,"Tuesday November 19,2024 8:31 AM GMT"
            IMG_0002.HEIC,AQ,no,yes,no,"Friday June 7,2024 1:12 PM GMT",0,"Friday June 7,2024 1:12 PM GMT"

            """.trimIndent().toByteArray(),
        )
    }

    private fun openFolder(root: File): ExportFiles {
        val listed = root.walk().filter { it.isFile }.map {
            ExportPick.Listed(it.relativeTo(root).invariantSeparatorsPath, it.length(), Uri.fromFile(it).toString())
        }.toList()
        val pick = ExportPick.Folder(root.name, listed) { FileSource(File(Uri.parse(it.location).path!!)) }
        return ExportFiles.open(listOf(pick), { FileInputStream(File(Uri.parse(it).path!!)) })
    }

    @Test
    fun importsWithDetailsWrittenBackFavouritesArchiveAndCopiesOnTheServer() = runTest {
        facebookAndApple()
        // The favourite IMG_0001 (8:31 GMT) is on the server, with seconds, from a backup.
        candidates = listOf(
            ServerMediaFile(7, "/Photos/2024/IMG_0001.HEIC", "image/heic", 1000, originalDateTime = 1_732_005_085),
        )
        val export = openFolder(File(folder.root, "export"))
        val plan = ImportPlanner.plan(export, ZoneOffset.UTC)
        assertEquals(3, plan.items.size)

        imports.run(account, export, plan, ImportOptions("/Photos"), ZoneOffset.UTC)

        val progress = imports.progress.value ?: error("no progress")
        assertEquals(LibraryImportProgress.Phase.FINISHED, progress.phase)
        assertEquals(1, progress.duplicates)
        assertEquals(2, progress.queued)
        assertEquals(1, progress.metadataAdded)
        assertTrue(progress.nothingLost)
        assertEquals("the report is written once, when it has finished", listOf(progress), reported)
        assertEquals(
            "the server's copy becomes a favourite",
            listOf("/Photos/2024/IMG_0001.HEIC" to true),
            files.favorites,
        )

        val rows = database.uploadDao().withStates(listOf("QUEUED")).associateBy { it.name }
        val facebook = rows.getValue("fb.jpg")
        assertEquals("/Photos/Facebook/2023", facebook.folder)
        assertEquals(1_693_560_000L, facebook.modifiedAt)
        assertTrue("a copy with the details written in", facebook.staged)
        val exif = ExifInterface(File(Uri.parse(facebook.sourceUri).path!!))
        assertEquals("2023:09:01 09:20:00", exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals("+00:00", exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL))
        assertEquals(47.36, exif.latLong!![0], 0.0001)
        assertEquals("EXIF has ASCII only: a comment", null, exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION))
        val actions = ImportActions.decode(facebook.importActions)!!
        assertEquals("Café am See", actions.caption)
        assertEquals("the position is in the file", null, actions.latitude)
        assertEquals(listOf(albumNames.getValue("Lake 2023")), actions.albumIds)

        val hidden = rows.getValue("IMG_0002.HEIC")
        assertEquals("hidden in iCloud: into the archive", "/.archive/Photos/iCloud Photos/2024", hidden.folder)
        assertFalse("read where it is", hidden.staged)
        assertTrue(hidden.sourceUri.startsWith("file://"))

        // The same exports again, once the queue sent them: everything is found on the server.
        candidates = candidates + listOf(
            ServerMediaFile(8, "/Photos/Facebook/2023/fb.jpg", "image/jpeg", 900, originalDateTime = 1_693_560_000),
            ServerMediaFile(
                9,
                "/.archive/Photos/iCloud Photos/2024/IMG_0002.HEIC",
                "image/heic",
                1100,
                originalDateTime = 1_717_765_940,
            ),
        )
        val again = openFolder(File(folder.root, "export"))
        imports.run(account, again, ImportPlanner.plan(again, ZoneOffset.UTC), ImportOptions("/Photos"))
        assertEquals(3, imports.progress.value?.duplicates)
        assertEquals(2, database.uploadDao().withStates(listOf("QUEUED")).size)
    }

    @Test
    fun filesInZipPartsAreReadFromThePart() = runTest {
        facebookAndApple()
        val zip = File(folder.root, "takeout.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            File(folder.root, "export").walk().filter { it.isFile }.forEach {
                out.putNextEntry(ZipEntry(it.relativeTo(File(folder.root, "export")).invariantSeparatorsPath))
                out.write(it.readBytes())
                out.closeEntry()
            }
        }
        val document = Uri.fromFile(zip).toString()
        val export = ExportFiles.open(listOf(ExportPick.Zip(FileSource(zip), document)), { error("no files") })
        val plan = ImportPlanner.plan(export, ZoneOffset.UTC)

        imports.run(account, export, plan, ImportOptions("/Photos", addMissingMetadata = false), ZoneOffset.UTC)

        val row = database.uploadDao().withStates(listOf("QUEUED")).single { it.name == "IMG_0002.HEIC" }
        assertTrue(ZipEntryUris.isZipEntry(row.sourceUri))
        assertEquals(1100L, row.size)
        val (part, entry) = ZipEntryUris.decode(row.sourceUri)!!
        assertEquals(document, part.toString())
        assertEquals("iCloud Photos Part 1 of 1/Photos/IMG_0002.HEIC", entry.path)
        val sources = ContentResolverUploadSources(context)
        val bytes = sources.content(row.sourceUri, row.size).open(100).use { it.readBytes() }
        assertEquals(1000, bytes.size)
        assertNotNull(sources.describe(row.sourceUri))
    }
}
