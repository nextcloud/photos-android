/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.discover.tags

import androidx.compose.ui.graphics.Color
import com.nextcloud.photos.core.model.Tag
import com.nextcloud.photos.core.model.TagMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagPickerUiStateTest {
    private val state = TagPickerUiState(
        loaded = true,
        tags = listOf(Tag(1, "Beach"), Tag(2, "Beach party"), Tag(3, "Team", canAssign = false)),
        counts = mapOf(1L to 2, 2L to 1),
        editable = 2,
    )

    @Test
    fun marksCountTheEditablePhotos() {
        assertEquals(TagMark.ALL, state.mark(state.tags[0]))
        assertEquals(TagMark.SOME, state.mark(state.tags[1]))
        assertEquals(TagMark.NONE, state.mark(state.tags[2]))
    }

    @Test
    fun aNewNameCanBeCreatedOnlineOnly() {
        assertTrue(state.copy(query = "Sunset").canCreate)
        // A tag of that name exists (any case): it is used instead.
        assertFalse(state.copy(query = " beach ").canCreate)
        assertFalse(state.copy(query = "  ").canCreate)
        assertFalse(state.copy(query = "Sunset", offline = true).canCreate)
        assertFalse(state.copy(query = "Sunset", editable = 0).canCreate)
    }

    @Test
    fun theQueryFiltersTheTags() {
        assertEquals(listOf(1L, 2L), state.copy(query = "bea").shown.map { it.id })
    }

    @Test
    fun restrictedTagsAndReadOnlyPhotosDoNotChange() {
        assertFalse(state.canChange(state.tags[2]))
        assertTrue(state.canChange(state.tags[0]))
        assertFalse(state.copy(editable = 0).canChange(state.tags[0]))
    }

    @Test
    fun tagColoursAreRead() {
        assertEquals(Color(0xFF0082C9), tagColor("#0082c9"))
        assertEquals(Color(0xFF0082C9), tagColor("0082C9"))
        assertNull(tagColor("blue"))
        assertNull(tagColor(null))
    }
}
