/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.upload

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.net.Uri
import android.os.PersistableBundle
import android.view.DragEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.photos.core.data.media.OriginalUris
import com.nextcloud.photos.core.model.AccountId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.shadows.DragEventBuilder

/** Drops into the app (SPEC §6.6, §7.24): which drags are taken and what a drop does, with fake drag events. */
@RunWith(AndroidJUnit4::class)
class DropHandlerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val alice = AccountId("alice@cloud.example.com")
    private val bob = AccountId("bob@cloud.example.com")
    private val types = mapOf(
        "content://files/a.jpg" to "image/jpeg",
        "content://files/b.mp4" to "video/mp4",
        "content://files/c.pdf" to "application/pdf",
    )

    private val uploads = mutableListOf<Pair<List<String>, Long?>>()
    private val own = mutableListOf<List<Long>>()
    private var requested = 0
    private var released = 0

    private fun handler(
        albumId: Long? = null,
        ownAccepted: Boolean = albumId != null,
        ownFromThisWindow: Boolean = false,
    ) = DropHandler(
        context = context,
        permissions = {
            requested++
            ({ released++ })
        },
        account = { alice },
        albumId = albumId,
        onOwnPhotos = if (ownAccepted) ({ ids: List<Long> -> own += ids }) else null,
        upload = { uris, album, onRead ->
            uploads += uris to album
            onRead()
        },
        ownFromThisWindow = ownFromThisWindow,
    )

    private fun description(vararg mimeTypes: String, account: AccountId? = null) =
        ClipDescription("drag", arrayOf(*mimeTypes)).apply {
            if (account !=
                null
            ) {
                extras = PersistableBundle().apply { putString(OriginalUris.EXTRA_ACCOUNT, account.value) }
            }
        }

    private fun clip(description: ClipDescription, vararg uris: Uri) =
        ClipData(description, ClipData.Item(uris.first())).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }

    private fun started(description: ClipDescription): DragEvent =
        DragEventBuilder.newBuilder().setAction(DragEvent.ACTION_DRAG_STARTED).setClipDescription(description).build()

    private fun drop(clip: ClipData): DragEvent = DragEventBuilder.newBuilder()
        .setAction(DragEvent.ACTION_DROP)
        .setClipData(clip)
        .setClipDescription(clip.description)
        .build()

    @Test
    fun photosAndVideosFromOtherAppsAreTakenEverywhere() {
        assertTrue(handler().accepts(started(description("image/jpeg"))))
        assertTrue(handler().accepts(started(description("text/plain", "video/mp4"))))
        assertTrue(handler(albumId = 3).accepts(started(description("image/heic"))))
        assertFalse(handler().accepts(started(description("text/plain"))))
        assertFalse(handler().accepts(started(description("application/pdf"))))
    }

    @Test
    fun ownPhotosAreTakenOnlyByAlbums() {
        val ours = description("image/jpeg", account = alice)
        assertFalse(handler().accepts(started(ours)))
        assertTrue(handler(albumId = 3).accepts(started(ours)))
        // Not from the grid in this window: that is no drop onto the album shown.
        val local = DragEventBuilder.newBuilder()
            .setAction(DragEvent.ACTION_DRAG_STARTED)
            .setClipDescription(ours)
            .setLocalState(listOf(11L))
            .build()
        assertFalse(handler(albumId = 3).accepts(local))
    }

    @Test
    fun albumCardsTakeOwnPhotosFromThisWindowToo() {
        // AL-4: from the album open next to the list onto another album's card.
        val local = DragEventBuilder.newBuilder()
            .setAction(DragEvent.ACTION_DRAG_STARTED)
            .setClipDescription(description("image/jpeg", account = alice))
            .setLocalState(listOf(11L))
            .build()
        assertTrue(handler(albumId = 4, ownFromThisWindow = true).accepts(local))
        val dropped = clip(description("image/jpeg", account = alice), OriginalUris.of(context, alice, 11))

        assertTrue(dropHandled(handler(albumId = 4, ownFromThisWindow = true), dropped))

        assertEquals(listOf(listOf(11L)), own)
        assertTrue(uploads.isEmpty())
    }

    @Test
    fun droppedFilesAreUploadedAndTheReadPermissionGivenBack() {
        val dropped = clip(
            description("image/*", "video/*", "application/pdf"),
            Uri.parse("content://files/a.jpg"),
            Uri.parse("content://files/b.mp4"),
            Uri.parse("content://files/c.pdf"),
            Uri.parse("file:///sdcard/d.jpg"),
        )

        assertTrue(dropHandled(handler(), dropped))

        assertEquals(listOf(listOf("content://files/a.jpg", "content://files/b.mp4") to null), uploads)
        assertEquals(1, requested)
        assertEquals(1, released)
    }

    @Test
    fun filesDroppedOntoAnAlbumAreUploadedIntoIt() {
        assertTrue(
            dropHandled(handler(albumId = 3), clip(description("image/jpeg"), Uri.parse("content://files/a.jpg"))),
        )
        assertEquals(listOf(listOf("content://files/a.jpg") to 3L), uploads)
    }

    @Test
    fun ownPhotosDroppedOntoAnAlbumAreAddedNotUploaded() {
        val dropped = clip(
            description("image/jpeg", account = alice),
            OriginalUris.of(context, alice, 11),
            OriginalUris.of(context, alice, 12),
        )

        assertTrue(dropHandled(handler(albumId = 3), dropped))

        assertEquals(listOf(listOf(11L, 12L)), own)
        assertTrue(uploads.isEmpty())
        assertEquals(1, released)
    }

    @Test
    fun ownPhotosDroppedOntoTheLibraryAreLeftAlone() {
        val dropped = clip(description("image/jpeg", account = alice), OriginalUris.of(context, alice, 11))

        assertFalse(dropHandled(handler(), dropped))

        assertTrue(own.isEmpty())
        assertTrue(uploads.isEmpty())
    }

    @Test
    fun photosOfAnotherAccountAreUploadedAsCopies() {
        val other = OriginalUris.of(context, bob, 5)
        val dropped = clip(description("image/jpeg", account = bob), other)
        shadowType(other.toString(), "image/jpeg")

        assertTrue(dropHandled(handler(albumId = 3), dropped))

        assertEquals(listOf(listOf(other.toString()) to 3L), uploads)
        assertTrue(own.isEmpty())
    }

    @Test
    fun aDropWithoutDataIsNotTaken() {
        val event = DragEventBuilder.newBuilder().setAction(DragEvent.ACTION_DROP).build()
        assertFalse(handler().drop(event))
        assertEquals(0, requested)
    }

    /** The drop, with the MIME types the providers would answer. */
    private fun dropHandled(handler: DropHandler, clip: ClipData): Boolean {
        types.forEach { (uri, type) -> shadowType(uri, type) }
        return handler.drop(drop(clip))
    }

    private fun shadowType(uri: String, type: String) {
        val authority = Uri.parse(uri).authority!!
        Robolectric.setupContentProvider(TypeProvider::class.java, authority)
        TypeProvider.types[uri] = type
    }
}
