/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.editing

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.accounts.AccountStorage
import com.nextcloud.photos.core.data.accounts.NewAccount
import com.nextcloud.photos.core.data.accounts.OwnCredentials
import com.nextcloud.photos.core.domain.editing.Adjustment
import com.nextcloud.photos.core.domain.editing.EditRecipe
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.domain.editing.RetouchPoint
import com.nextcloud.photos.core.domain.editing.RetouchStroke
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.testing.FakeAccountRepository
import com.nextcloud.photos.core.testing.FakeSharedFileService
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** Copy Edits and Paste Edits (as iOS `EditClipboard` and `EditBatch`, iOS SPEC §21.6.5). */
@RunWith(AndroidJUnit4::class)
class EditLooksTest {
    private val accounts = FakeAccountRepository()
    private val files = FakeSharedFileService()
    private val now = Instant.ofEpochSecond(1_800_000_000)
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private lateinit var account: Account

    @Before
    fun setUp() = runTest {
        account =
            accounts.add(NewAccount.Own("https://cloud.example.com", "looks", "Looks", OwnCredentials("looks", "pw")))
    }

    private fun TestScope.library() = EditLibrary(
        AccountStorage(ApplicationProvider.getApplicationContext()),
        AccountCredentialsProvider(accounts),
        files,
        clock,
        this,
        StandardTestDispatcher(testScheduler),
    )

    private fun item(fileId: Long, kind: MediaKind = MediaKind.IMAGE) = MediaItem(
        fileId = fileId, path = "/Photos/$fileId.jpg", name = "$fileId.jpg", mimeType = "image/jpeg", kind = kind,
        size = 1, etag = "e$fileId", modifiedTime = 0, uploadTime = null, captureTime = 0, width = 40, height = 30,
        latitude = null, longitude = null, place = null, placeCountry = null, favorite = false, permissions = "RGDNVW",
        mountType = null, ownerId = null, hasPreview = true, blurHash = null, livePhotoPeer = null,
        isLivePhotoVideo = false, caption = null,
    )

    @Test
    fun copyTakesTheLookAndPasteKeepsTheTargetsGeometryAndRemovals() = runTest {
        val edits = library()
        val looks = EditLooks(edits, clock)
        val stroke = RetouchStroke.brush(0.05, listOf(RetouchPoint(0.5, 0.5)))
        val source = PhotoEdits(rotation = 1, retouch = listOf(stroke)).with(Adjustment.EXPOSURE, 0.6)
        edits.save(account, 1, EditRecipe(source))
        // Only turned: nothing to copy.
        edits.save(account, 2, EditRecipe(PhotoEdits(rotation = 3, retouch = listOf(stroke))))
        assertFalse(looks.canCopy(account.id, 2))
        assertFalse(looks.copy(account.id, 2))
        assertNull(looks.clipboard.value)
        assertTrue(looks.copy(account.id, 1))
        val look = looks.clipboard.value!!
        assertEquals(0, look.edits.rotation)
        assertTrue(look.edits.retouch.isEmpty())

        val pasted = looks.paste(account, listOf(item(2), item(3), item(4, MediaKind.VIDEO)), look)
        assertEquals(setOf(2L, 3L), pasted.before.keys)
        val two = edits.recipe(account.id, 2)!!
        assertEquals(0.6, two.edits[Adjustment.EXPOSURE], 0.0)
        assertEquals(3, two.edits.rotation)
        assertEquals(listOf(stroke), two.edits.retouch)
        assertEquals(now, two.updatedAt)
        // A photo without an edit gets a new recipe naming its original.
        assertEquals(EditRecipe.Original("3.jpg", "e3", 40, 30), edits.recipe(account.id, 3)!!.original)
        assertNull(edits.recipe(account.id, 4))

        looks.undo(account, pasted)
        assertEquals(PhotoEdits(rotation = 3, retouch = listOf(stroke)), edits.recipe(account.id, 2)!!.edits)
        assertNull(edits.recipe(account.id, 3))
    }

    /** A recipe of a newer format is never overwritten by a paste. */
    @Test
    fun aNewerFormatIsLeftAlone() = runTest {
        val edits = library()
        val looks = EditLooks(edits, clock)
        val newer = """{"format":"nextcloud-photos-edit","version":9,"updatedAt":"2026-01-01T00:00:00Z"}"""
        files.put(EditRecipe.path(5), newer)
        edits.sync(account)
        looks.copy(EditRecipe(PhotoEdits().with(Adjustment.CONTRAST, 1.2)))
        val pasted = looks.paste(account, listOf(item(5)), looks.clipboard.value!!)
        assertEquals(0, pasted.count)
        assertTrue(edits.stored(account.id, 5) is StoredEdit.NewerFormat)
    }
}
