/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagTest {
    @Test
    fun marksTellOnHowManyPhotosATagIs() {
        assertEquals(TagMark.NONE, TagMark.of(0, 3))
        assertEquals(TagMark.SOME, TagMark.of(1, 3))
        assertEquals(TagMark.ALL, TagMark.of(3, 3))
        assertEquals(TagMark.ALL, TagMark.of(1, 1))
    }

    @Test
    fun tappingGivesTheTagUnlessAllHaveIt() {
        assertTrue(TagMark.NONE.assignsOnTap)
        assertTrue(TagMark.SOME.assignsOnTap)
        assertFalse(TagMark.ALL.assignsOnTap)
    }

    @Test
    fun restrictedTagsAreReadOnly() {
        // Recognize's object tags: visible, not user-assignable.
        val recognize = Tag(1, "Dog", userAssignable = false, canAssign = true)
        assertFalse(recognize.inPicker)
        assertFalse(recognize.editable)
        val groupOnly = Tag(2, "Team", canAssign = false)
        assertTrue(groupOnly.inPicker)
        assertFalse(groupOnly.editable)
        assertTrue(Tag(3, "Beach").editable)
    }

    @Test
    fun namesAreTrimmed() {
        assertEquals("Beach", Tags.name("  Beach "))
        assertNull(Tags.name("   "))
    }

    @Test
    fun findsTagsByNameInAnyCase() {
        val tags = listOf(Tag(1, "Beach"), Tag(2, "Mountains"), Tag(3, "Beach party"))
        assertEquals(listOf(1L, 3L), Tags.filter(tags, " bea").map { it.id })
        assertEquals(tags, Tags.filter(tags, ""))
        assertEquals(1L, Tags.named(tags, "BEACH ")?.id)
        assertNull(Tags.named(tags, "Beac"))
    }

    @Test
    fun onlyFilesTheUserMayChangeCanBeTagged() {
        val own = item("/Photos/a.jpg", "RGDNVW")
        assertTrue(Tags.canTag(own))
        assertFalse(Tags.canTag(own.copy(permissions = "RGDNV")))
        assertFalse(Tags.canTag(own.copy(permissions = null)))
        // Others' photos in an album shared with the user.
        assertFalse(Tags.canTag(item(MediaPaths.sharedAlbumChild("bob", "Trip", "a.jpg"), "RGDNVW")))
    }

    private fun item(path: String, permissions: String?) = MediaItem(
        fileId = 1,
        path = path,
        name = path.substringAfterLast('/'),
        mimeType = "image/jpeg",
        kind = MediaKind.IMAGE,
        size = 1,
        etag = "e",
        modifiedTime = 0,
        uploadTime = null,
        captureTime = 0,
        width = null,
        height = null,
        latitude = null,
        longitude = null,
        place = null,
        placeCountry = null,
        favorite = false,
        permissions = permissions,
        mountType = null,
        ownerId = null,
        hasPreview = true,
        blurHash = null,
        livePhotoPeer = null,
        isLivePhotoVideo = false,
        caption = null,
    )
}
