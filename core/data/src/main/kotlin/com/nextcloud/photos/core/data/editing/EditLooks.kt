/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.editing

import com.nextcloud.photos.core.domain.editing.EditRecipe
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Copy Edits and Paste Edits (SPEC §7.16, as iOS `EditClipboard` and `EditBatch`, iOS SPEC §21.6.5): the look of one
 * edit — everything but crop, turns, straighten, mirror, removed objects and the original's description — copied once
 * for the whole app, and pasted on one photo or a selection, whose own crop, turns and removed objects stay.
 */
@Singleton
class EditLooks @Inject constructor(private val edits: EditLibrary, private val clock: Clock) {
    private val copied = MutableStateFlow<EditRecipe?>(null)

    /** The look Copy Edits took last (one clipboard for the app, as in Photos); null before. */
    val clipboard: StateFlow<EditRecipe?> = copied.asStateFlow()

    /** Copies the look of [recipe]; nothing when it has none. */
    fun copy(recipe: EditRecipe) {
        if (recipe.hasLook) copied.value = recipe.look
    }

    /** The edit of [fileId] has a look Copy Edits can take (as iOS `EditBatch.copySource`). */
    fun canCopy(account: AccountId, fileId: Long): Boolean = edits.recipe(account, fileId)?.hasLook == true

    /** Copies the look of [fileId]'s edit; false when it has none. */
    fun copy(account: AccountId, fileId: Long): Boolean {
        val recipe = edits.recipe(account, fileId)?.takeIf { it.hasLook } ?: return false
        copy(recipe)
        return true
    }

    /**
     * Gives each photo of [items] the look of [look] (as iOS `EditBatch.recipes`): its own edit (or none) with that
     * look, its crop and turns kept; videos are left out, and so are photos whose edit is of a newer format (it is
     * never overwritten without the editor's question). Returns what the photos had, for [undo].
     */
    suspend fun paste(account: Account, items: List<MediaItem>, look: EditRecipe): PastedEdits {
        val now = clock.instant()
        val before = mutableMapOf<Long, EditRecipe?>()
        items.filter { it.kind == MediaKind.IMAGE }.distinctBy { it.fileId }.forEach { item ->
            val target = withLook(account.id, item, look) ?: return@forEach
            before[item.fileId] = target.own
            edits.save(account, item.fileId, target.recipe.let { it.edited(it.edits, now) })
        }
        return PastedEdits(before)
    }

    /**
     * The edit [item] gets from [look] (as iOS `EditBatch.recipes`): its own edit (or none) with that look, its crop,
     * turns and removed objects kept; null for a photo whose edit is of a newer format, which is never overwritten
     * without the editor's question.
     */
    suspend fun withLook(account: AccountId, item: MediaItem, look: EditRecipe): LookTarget? {
        val own = when (val stored = edits.stored(account, item.fileId)) {
            is StoredEdit.NewerFormat -> return null
            is StoredEdit.Recipe -> stored.recipe
            StoredEdit.None -> null
        }
        val base = own ?: EditRecipe(original = EditRecipe.Original(item.name, item.etag, item.width, item.height))
        return LookTarget(own, base.withLook(look))
    }

    /** Puts back the edits [pasted] replaced (a photo without one is reverted), as the user's newest change. */
    suspend fun undo(account: Account, pasted: PastedEdits) {
        val now = clock.instant()
        pasted.before.forEach { (fileId, recipe) ->
            if (recipe ==
                null
            ) {
                edits.revert(account, fileId)
            } else {
                edits.save(account, fileId, recipe.edited(recipe.edits, now))
            }
        }
    }
}

/** The edit a photo had ([own], null for none) and the one it gets with a pasted look ([recipe]). */
data class LookTarget(val own: EditRecipe?, val recipe: EditRecipe)

/** What Paste Edits replaced, by file id (null: the photo had no edit); [count] photos got the look. */
data class PastedEdits(val before: Map<Long, EditRecipe?>) {
    val count: Int get() = before.size
}
