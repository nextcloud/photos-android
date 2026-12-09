/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.organize

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.data.features.ServerFeaturesRepository
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.library.toEntityForTest
import com.nextcloud.photos.core.data.outbox.Outbox
import com.nextcloud.photos.core.database.library.MediaCaptureEntity
import com.nextcloud.photos.core.domain.organize.DateAdjustment
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.MetadataEdit
import com.nextcloud.photos.core.model.MetadataProblem
import com.nextcloud.photos.core.model.ServerFeatures
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.NetworkFailure
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeAlbumService
import com.nextcloud.photos.core.testing.FakeFileOperations
import com.nextcloud.photos.core.testing.FakeTagService
import com.nextcloud.photos.core.testing.remotePhoto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.time.Clock
import java.time.ZoneId
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class MetadataEditorTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val files = FakeFileOperations()
    private val accounts = FakeAccountRepository()
    private val features = MutableStateFlow<ServerFeatures?>(ServerFeatures(serverVersion = "35.0.0"))
    private val zone = ZoneId.of("Europe/Berlin")
    private lateinit var databases: LibraryDatabases
    private lateinit var outbox: Outbox
    private lateinit var editor: MetadataEditor
    private lateinit var account: Account
    private val downloads = mutableListOf<Long>()

    @Before
    fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        databases = LibraryDatabases(context, AccountStorage(context))
        outbox = Outbox(
            databases,
            AccountCredentialsProvider(accounts),
            files,
            FakeAlbumService(),
            { },
            Clock.system(ZoneOffset.UTC),
            FakeTagService(),
        )
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "alice", "Alice", OwnCredentials("alice", "pw")))
        val shared = remotePhoto(3).copy(mountType = "shared", ownerId = "bob")
        val heic = remotePhoto(4, path = "/Photos/IMG_4.heic", mimeType = "image/heic")
        val located = remotePhoto(5).copy(latitude = 38.7, longitude = -9.1, place = "Lisbon", placeCountry = "pt")
        databases.get(account.id).mediaDao().upsert(
            listOf(remotePhoto(1), remotePhoto(2), shared, heic, located).map { it.toEntityForTest() },
        )
        editor = MetadataEditor(
            databases = databases,
            library = LibraryRepository(databases),
            outbox = outbox,
            features = object : ServerFeaturesRepository {
                override fun observe(id: AccountId): Flow<ServerFeatures?> = features

                override suspend fun refresh(account: Account, force: Boolean) = Result.success(features.value!!)
            },
            credentials = AccountCredentialsProvider(accounts),
            files = files,
            download = { _, item ->
                downloads += item.fileId
                File(folder.root, "original-${item.fileId}.jpg").apply { writeBytes(JPEG) }
            },
            workDir = { File(folder.root, "work") },
            zone = { zone },
        )
    }

    @After
    fun tearDown() = runTest { databases.cleanUp(account.id) }

    private val media get() = databases.get(account.id).mediaDao()
    private val captures get() = databases.get(account.id).mediaCaptureDao()

    private suspend fun shiftEdits(ids: List<Long>, hours: Long): List<MetadataEdit> =
        editor.photos(account, ids).mapNotNull { (_, photo) -> DateAdjustment(shift = hours * HOUR).edit(photo, zone) }

    @Test
    fun onNextcloud35TheOutboxSendsTheChange() = runTest {
        val before = media.get(1)!!.captureTime
        val result = editor.apply(account, shiftEdits(listOf(1), 2))

        assertEquals(1, result.changed)
        assertFalse(result.rewroteFiles)
        // The timeline moves at once.
        assertEquals(before + 2 * HOUR, media.get(1)!!.captureTime)

        outbox.run(account)
        assertEquals(
            listOf(FakeFileOperations.MetadataCall("/Photos/IMG_1.jpg", before + 2 * HOUR, null, null, false)),
            files.metadata,
        )
        assertTrue(files.replaced.isEmpty())
    }

    @Test
    fun otherUsersFilesAndOnlyThoseAreSkipped() = runTest {
        val result = editor.apply(account, shiftEdits(listOf(1, 3, 4), 1))

        assertEquals(2, result.changed)
        assertEquals(listOf("IMG_3.jpg" to MetadataProblem.READ_ONLY), result.problems)
    }

    @Test
    fun aPlaceIsSetAndItsNameWaitsForTheServer() = runTest {
        val result = editor.apply(account, listOf(MetadataEdit(5, latitude = 48.85, longitude = 2.35)))

        assertEquals(1, result.changed)
        val row = media.get(5)!!
        assertEquals(48.85, row.latitude!!, 0.0)
        assertNull(row.place)
        // Undo gives the old place back.
        assertEquals(38.7, result.undo.single().latitude!!, 0.0)
        outbox.run(account)
        assertEquals(48.85, files.metadata.single().latitude!!, 0.0)
    }

    @Test
    fun undoPutsBackDateAndPlace() = runTest {
        val before = media.get(5)!!
        val change = shiftEdits(listOf(5), 3).single().copy(removeLocation = true)
        val result = editor.apply(account, listOf(change))
        assertNull(media.get(5)!!.latitude)

        editor.apply(account, result.undo)

        val after = media.get(5)!!
        assertEquals(before.captureTime, after.captureTime)
        assertEquals(38.7, after.latitude!!, 0.0)
    }

    @Test
    fun aRefusedChangeIsTakenBack() = runTest {
        val before = media.get(1)!!.captureTime
        editor.apply(account, shiftEdits(listOf(1), 1))
        files.failure = NetworkException(NetworkFailure.OTHER, httpStatus = 403)

        outbox.run(account)

        assertEquals(before, media.get(1)!!.captureTime)
    }

    @Test
    fun aZoneChangeKeepsTheOffsetInTheIndex() = runTest {
        val edit = editor.photos(account, listOf(1)).single().let { (_, photo) ->
            DateAdjustment(zone = ZoneId.of("Asia/Tokyo")).edit(photo, zone)!!
        }

        editor.apply(account, listOf(edit))

        val row = media.get(1)!!
        val capture = captures.captures(listOf(1L)).single()
        assertEquals(NINE_HOURS, capture.captureOffset)
        assertEquals(
            edit.captureTime,
            CaptureTime.resolve(row.captureTime, capture.localTime, capture.captureOffset, zone).instant,
        )
    }

    @Test
    fun olderServersGetTheChangeWrittenIntoTheFile() = runTest {
        features.value = ServerFeatures(serverVersion = "33.0.5")
        captures.store(listOf(MediaCaptureEntity(1, "e1", null, null)))
        val edit = shiftEdits(listOf(1), 1).single().copy(latitude = 38.7174, longitude = -9.1331)

        val result = editor.apply(account, listOf(edit, MetadataEdit(4, latitude = 1.0, longitude = 2.0)))

        assertTrue(result.rewroteFiles)
        assertEquals(1, result.changed)
        assertEquals(listOf("IMG_4.heic" to MetadataProblem.UNSUPPORTED_FORMAT), result.problems)
        val upload = files.replaced.single()
        assertEquals("/Photos/IMG_1.jpg", upload.path)
        assertEquals("e1", upload.ifMatch)
        // The uploaded copy carries the new date and place; the cached original is untouched.
        val written = File(folder.root, "check.jpg").apply { writeBytes(upload.bytes) }
        val (date, offset, position) = MetadataRewriter.read(written)
        assertEquals(MetadataRewriter.exifDate(edit.localTime!!), date)
        assertNull(offset)
        assertEquals(38.7174, position!![0], 1e-4)
        assertTrue(File(folder.root, "original-1.jpg").readBytes().contentEquals(JPEG))
        // The index has the new version with the new time.
        val row = media.get(1)!!
        assertEquals("new-etag", row.etag)
        assertEquals(edit.captureTime, row.captureTime)
        assertEquals(edit.localTime, captures.captures(listOf(1L)).single { it.etag == "new-etag" }.localTime)
        assertTrue(outbox.pendingCount(account.id).first() == 0)
    }

    @Test
    fun aFileChangedOnTheServerIsReported() = runTest {
        features.value = ServerFeatures(serverVersion = "34.0.0")
        files.failure = NetworkException(NetworkFailure.OTHER, httpStatus = 412)

        val result = editor.apply(account, shiftEdits(listOf(1), 1))

        assertEquals(0, result.changed)
        assertEquals(listOf("IMG_1.jpg" to MetadataProblem.CHANGED_ON_SERVER), result.problems)
        assertTrue(result.undo.isEmpty())
    }

    companion object {
        private const val HOUR = 3_600L
        private const val NINE_HOURS = 32_400

        /** A 1×1 JPEG without EXIF. */
        val JPEG: ByteArray = Base64.decode(
            "/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAP//////////////////////////////////////////////////////////" +
                "////////////////////////////wgALCAABAAEBAREA/8QAFBABAAAAAAAAAAAAAAAAAAAAAP/aAAgBAQABPxA=",
            Base64.DEFAULT,
        )
    }
}
