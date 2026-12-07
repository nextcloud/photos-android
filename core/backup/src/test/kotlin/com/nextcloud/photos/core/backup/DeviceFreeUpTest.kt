/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.backup

import android.content.Context
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.model.BackupSettings
import com.nextcloud.photos.core.model.BackupState
import com.nextcloud.photos.core.model.FreeUpEstimate
import com.nextcloud.photos.core.model.FreeUpKeepPeriod
import com.nextcloud.photos.core.model.FreeUpKeepReason
import com.nextcloud.photos.core.model.FreeUpOptions
import com.nextcloud.photos.core.model.FreeUpPlan
import com.nextcloud.photos.core.model.FreeUpTally
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.testing.FakeMediaStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import java.security.MessageDigest
import kotlin.random.Random

/**
 * "Free up space on this device" over the ledger, Robolectric's MediaStore ([FakeMediaStore]) and a server in memory
 * (SPEC §7.18.8): only files that are on the server with the same size are offered, the last check compares checksums,
 * the system's trash request carries exactly those files, and the ledger keeps them as on the server, not on the
 * device.
 */
@RunWith(AndroidJUnit4::class)
class DeviceFreeUpTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = FakeBackupServer()
    private lateinit var media: FakeMediaStore
    private lateinit var backup: BackupHarness
    private val noKeep = FreeUpOptions(keepRecent = FreeUpKeepPeriod.NONE, keepFavorites = false)

    @Before
    fun setUp() {
        media = Robolectric.setupContentProvider(FakeMediaStore::class.java, MediaStore.AUTHORITY)
        backup = BackupHarness(lookup = server, filesApp = { server })
        backup.settings { BackupSettings(wanted = true, setUp = true) }
    }

    @After
    fun tearDown() = backup.cleanUp()

    /** A Camera photo that the server has at its Files path with the same size (found by duplicate protection). */
    private fun backedUp(
        name: String,
        taken: Long = OLD,
        favorite: Boolean = false,
        checksums: List<String> = emptyList(),
    ): Long {
        val bytes = "$name-bytes".toByteArray()
        val id = media.insert(
            CAMERA,
            name,
            bytes = bytes,
            dateModified = taken / MILLIS,
            dateTaken = taken,
            favorite = favorite,
        )
        server.put("/InstantUpload/Camera/$name", bytes.size.toLong(), taken / MILLIS, checksums = checksums)
        return id
    }

    private fun notOnServer(name: String) = media.insert(
        CAMERA,
        name,
        bytes = name.toByteArray(),
        dateModified =
            OLD / MILLIS,
    )

    private fun plan(options: FreeUpOptions = noKeep): FreeUpPlan =
        runBlocking { backup.freeUp.plan(backup.account, options) }

    private fun recheck(ids: Collection<Long>, options: FreeUpOptions = noKeep): FreeUpPlan =
        runBlocking { backup.freeUp.recheck(backup.account, ids, options) }

    private fun FreeUpPlan.ids() = candidates.map { it.mediaStoreId }

    @Test
    fun onlyFilesOnTheServerAreOfferedNewestFirst() {
        val first = backedUp("IMG_1.jpg", OLD)
        val second = backedUp("IMG_2.jpg", OLD + DAY)
        val waiting = notOnServer("IMG_3.jpg")
        backup.scanAndReconcile()
        assertEquals(BackupState.QUEUED, backup.row(waiting).state)
        val reads = server.folderReads

        val plan = plan()

        assertEquals(listOf(second, first), plan.ids())
        assertEquals(("IMG_1.jpg-bytes".length + "IMG_2.jpg-bytes".length).toLong(), plan.bytes)
        assertTrue("what is not backed up is not even counted", plan.kept.isEmpty())
        assertEquals("one listing per server folder", 1, server.folderReads - reads)
        assertEquals(
            FreeUpEstimate(2, plan.bytes),
            runBlocking { backup.freeUp.estimate(backup.account.id, noKeep) },
        )
    }

    @Test
    fun keepOptionsKeepFavouritesAndRecentPhotos() {
        val favourite = backedUp("IMG_1.jpg", favorite = true)
        val recent = backedUp("IMG_2.jpg", taken = backup.now - DAY)
        val old = backedUp("IMG_3.jpg")
        backup.scanAndReconcile()

        val plan = plan(FreeUpOptions())

        assertEquals(listOf(old), plan.ids())
        assertEquals(setOf(FreeUpKeepReason.FAVORITE, FreeUpKeepReason.RECENT), plan.kept.keys)
        assertEquals(1, plan.kept.getValue(FreeUpKeepReason.FAVORITE).count)
        assertEquals(listOf(recent, old, favourite).sorted(), plan(noKeep).ids().sorted())
    }

    @Test
    fun whatTheServerDoesNotConfirmStays() {
        val missing = backedUp("IMG_1.jpg")
        val resized = backedUp("IMG_2.jpg")
        val replaced = backedUp("IMG_3.jpg")
        val fine = backedUp("IMG_4.jpg")
        backup.scanAndReconcile()
        assertTrue(listOf(missing, resized, replaced, fine).all { backup.row(it).state == BackupState.MATCHED })

        server.files.removeAll { it.path.endsWith("IMG_1.jpg") }
        server.files.replaceAll { if (it.path.endsWith("IMG_2.jpg")) it.copy(size = it.size + 1) else it }
        server.files.replaceAll { if (it.path.endsWith("IMG_3.jpg")) it.copy(fileId = 999) else it }

        val plan = plan()

        assertEquals(listOf(fine), plan.ids())
        assertEquals(mapOf(FreeUpKeepReason.NOT_VERIFIED to FreeUpTally(3, 3L * "IMG_1.jpg-bytes".length)), plan.kept)
    }

    @Test
    fun aFileChangedOnTheDeviceSinceTheBackupStays() {
        val edited = backedUp("IMG_1.jpg")
        backup.scanAndReconcile()
        // Edited in another app: no pass has seen it yet.
        media.update(edited, "date_modified" to OLD / MILLIS + 60, bytes = "edited, longer".toByteArray())

        val plan = plan()

        assertTrue(plan.candidates.isEmpty())
        assertEquals(setOf(FreeUpKeepReason.CHANGED), plan.kept.keys)
    }

    @Test
    fun theServerUnreachableOffersNothing() {
        backedUp("IMG_1.jpg")
        backup.scanAndReconcile()
        server.offline = true
        try {
            plan()
            fail("expected the server's failure")
        } catch (_: NetworkException) {
            // nothing offered
        }
    }

    @Test
    fun theLastCheckComparesChecksums() {
        val sha = backedUp("IMG_1.jpg", checksums = listOf("SHA256:${sha256("IMG_1.jpg-bytes")}"))
        val sha1 = backedUp("IMG_2.jpg", checksums = listOf("SHA1:${sha1("IMG_2.jpg-bytes")} ADLER32:1234"))
        val noChecksum = backedUp("IMG_3.jpg")
        val other = backedUp("IMG_4.jpg", checksums = listOf("SHA256:${sha256("IMG_4.jpg-bytez")}"))
        backup.scanAndReconcile()
        val all = listOf(sha, sha1, noChecksum, other)
        assertEquals("the first check lists sizes only", all.sorted(), plan().ids().sorted())

        val last = recheck(all)

        assertEquals(listOf(sha, sha1, noChecksum).sorted(), last.ids().sorted())
        assertEquals(1, last.kept.getValue(FreeUpKeepReason.NOT_VERIFIED).count)
    }

    @Test
    fun theLastCheckSeesNewFavouritesAndOnlyTheChosenFiles() {
        val one = backedUp("IMG_1.jpg")
        val two = backedUp("IMG_2.jpg")
        val three = backedUp("IMG_3.jpg")
        backup.scanAndReconcile()
        media.update(two, "is_favorite" to 1)

        val last = recheck(listOf(one, two), FreeUpOptions(FreeUpKeepPeriod.NONE, keepFavorites = true))

        assertEquals(listOf(one), last.ids())
        assertFalse(three in last.ids())
        assertEquals(setOf(FreeUpKeepReason.FAVORITE), last.kept.keys)
    }

    @Test
    fun theTrashRequestCarriesTheVerifiedFilesAndTheLedgerFollows() {
        val one = backedUp("IMG_1.jpg")
        val two = backedUp("IMG_2.jpg")
        val waiting = notOnServer("IMG_3.jpg")
        backup.scanAndReconcile()
        val verified = recheck(plan().ids()).candidates

        val remover = DeviceMediaRemover(context)
        assertTrue(remover.trash)
        val requests = remover.trashRequests(verified.map { DeviceMediaRemover.uri(it.item) })

        assertEquals(1, requests.size)
        assertEquals(FakeMediaStore.TRASH_REQUEST, media.requests.single().method)
        assertEquals(
            listOf(one, two).sorted(),
            media.requests.single().uris.map { it.lastPathSegment!!.toLong() }.sorted(),
        )
        // The user allows it.
        media.allowRequests()
        val removal = runBlocking { backup.freeUp.removed(backup.account.id, verified.map { it.item }) }

        assertEquals(2, removal.count)
        assertEquals(setOf(one, two), removal.mediaStoreIds)
        assertTrue(media.trashed(one) && media.trashed(two))
        assertFalse(media.trashed(waiting))
        for (id in listOf(one, two)) {
            val row = backup.rows().single { it.mediaStoreId == id }
            assertEquals(BackupState.MATCHED, row.state)
            assertFalse(row.present)
        }
        // A pass afterwards agrees, uploads nothing again and the files are not "not backed up".
        backup.scanAndReconcile()
        assertEquals(
            listOf(waiting),
            runBlocking { backup.ledger.notBackedUp(backup.account.id).first() }.map {
                it.mediaStoreId
            },
        )
        assertTrue(plan().candidates.isEmpty())
        assertEquals(2, server.files.size)
    }

    @Test
    fun aDeclinedRequestChangesNothing() {
        val one = backedUp("IMG_1.jpg")
        backup.scanAndReconcile()
        val verified = recheck(listOf(one)).candidates
        DeviceMediaRemover(context).trashRequests(verified.map { DeviceMediaRemover.uri(it.item) })
        // The user declines: the request is never applied.
        val removal = runBlocking { backup.freeUp.removed(backup.account.id, verified.map { it.item }) }

        assertEquals(0, removal.count)
        assertTrue(backup.row(one).present)
        assertEquals(listOf(one), plan().ids())
    }

    @Test
    fun deletingANotBackedUpPhotoForgetsItsRow() {
        val waiting = notOnServer("IMG_1.jpg")
        backup.scanAndReconcile()
        val row = backup.row(waiting)

        DeviceMediaRemover(context).trashRequests(listOf(DeviceMediaRemover.uri(row)))
        media.allowRequests()
        runBlocking { backup.freeUp.removed(backup.account.id, listOf(row)) }

        assertTrue(backup.rows().none { it.mediaStoreId == waiting })
    }

    /**
     * Whatever happens on the server and the device between the checks, every file the last check lets go is on the
     * server at its path with its id and the device's size, and matches the server's checksum where there is one.
     */
    @Test
    fun nothingUnverifiedIsEverOffered() {
        val random = Random(SEED)
        val ids = (1..FILES).map { n ->
            val checksum = random.nextBoolean()
            backedUp(
                "IMG_$n.jpg",
                taken = OLD + n * DAY,
                checksums = if (checksum) listOf("SHA256:${sha256("IMG_$n.jpg-bytes")}") else emptyList(),
            )
        }
        repeat(FILES / 2) { notOnServer("NEW_$it.jpg") }
        backup.scanAndReconcile()
        // Changes after the backup: on the server and on the device.
        ids.forEachIndexed { index, id -> change(random.nextInt(CHANGES), index, id) }
        val last = recheck(ids, FreeUpOptions(FreeUpKeepPeriod.NONE, keepFavorites = true))

        assertTrue(last.candidates.isNotEmpty())
        assertTrue(last.keptCount > 0)
        for (candidate in last.candidates) {
            val row = backup.row(candidate.mediaStoreId)
            val file = server.files.single { it.path == row.remotePath }
            val device = MediaStoreDeviceMedia(context).read(row.volume, listOf(candidate.mediaStoreId))!!.single()
            assertTrue(row.state.isOnServer)
            assertEquals(row.remoteFileId, file.fileId)
            assertEquals(device.size, file.size)
            assertEquals(row.size, device.size)
            assertEquals(row.dateModified, device.dateModified)
            assertFalse(device.favorite)
            file.checksums.firstOrNull()?.let {
                assertEquals("SHA256:${sha256(row.displayName + "-bytes")}", it)
            }
        }
    }

    /** One change after the backup, on the server or on the device, of the photo [index] (0: none and more). */
    private fun change(kind: Int, index: Int, id: Long) {
        val path = "/InstantUpload/Camera/IMG_${index + 1}.jpg"
        when (kind) {
            0 -> server.files.removeAll { it.path == path }

            1 -> server.files.replaceAll { if (it.path == path) it.copy(size = it.size + 1) else it }

            2 -> server.files.replaceAll { if (it.path == path) it.copy(fileId = it.fileId + 1000) else it }

            3 -> server.files.replaceAll {
                if (it.path == path) it.copy(checksums = listOf("SHA256:${sha256("other")}")) else it
            }

            4 -> media.update(id, "date_modified" to OLD / MILLIS + 1)

            5 -> media.update(id, bytes = "longer bytes than before ${index + 1}".toByteArray())

            6 -> media.update(id, "is_favorite" to 1)

            else -> Unit
        }
    }

    private fun sha256(text: String) = hex("SHA-256", text)

    private fun sha1(text: String) = hex("SHA-1", text)

    private fun hex(algorithm: String, text: String) =
        MessageDigest.getInstance(algorithm).digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val CAMERA = "DCIM/Camera/"
        const val MILLIS = 1000L
        const val DAY = 86_400_000L
        const val OLD = 1_764_900_000_000L
        const val SEED = 2026
        const val FILES = 40
        const val CHANGES = 9
    }
}
