/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.editing

import com.nextcloud.photos.core.data.editing.EditLooks
import com.nextcloud.photos.core.data.editing.EditPresetLibrary
import com.nextcloud.photos.core.data.editing.PastedEdits
import com.nextcloud.photos.core.domain.editing.BuiltInPreset
import com.nextcloud.photos.core.domain.editing.EditPreset
import com.nextcloud.photos.core.domain.editing.EditRecipe
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.AccountId
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Paste Edits and a preset on a selection (SPEC §7.16, as iOS `PhotoTaskModel.applyLook`, iOS SPEC §21.6.5, §21.6.6):
 * every photo gets the look as one undoable change of recipes. With "Apply Edits to the File" on, each photo that can
 * be — a JPEG of the user's own files they may write — is written into its file instead (its original kept as a named
 * version first, as Done in the editor); the others get the recipe.
 */
class LookBatch @Inject constructor(
    private val looks: EditLooks,
    private val saver: EditedFileSaver,
    private val settings: EditorSettings,
    private val userPresets: EditPresetLibrary,
) {
    /**
     * The presets "Apply Preset" offers (as the editor's Presets tool): the built-in ones whose masks this device
     * finds, then the user's own, newest first.
     */
    fun presets(account: AccountId): Flow<List<EditPreset>> = userPresets.presets(account).map { own ->
        BuiltInPreset.entries.filter { EditMasks.targets.containsAll(it.segmentations) }.map { it.preset } + own
    }

    /**
     * Applies [look] to the photos of [items] (videos left out). [onProgress] gets the files written so far and how
     * many there are, before each one. Cancelling stops before the next file; the recipes are saved first either way.
     */
    suspend fun apply(
        account: Account,
        items: List<MediaItem>,
        look: EditRecipe,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): LookBatchResult {
        val photos = items.filter { it.kind == MediaKind.IMAGE }.distinctBy { it.fileId }
        val (toFile, asRecipe) = if (settings.applyToFile) {
            photos.partition { saver.overwriteProblem(it) == null }
        } else {
            emptyList<MediaItem>() to photos
        }
        val pasted = looks.paste(account, asRecipe, look)
        var written = 0
        var failed = 0
        try {
            toFile.forEachIndexed { index, item ->
                onProgress(index, toFile.size)
                val target = looks.withLook(account.id, item, look)
                when {
                    // A recipe of a newer format is never replaced without the editor's question.
                    target == null -> failed++

                    saver.overwrite(account, item, target.recipe.edits, syncAfter = false) == null -> written++

                    else -> failed++
                }
            }
        } finally {
            if (written > 0) withContext(NonCancellable) { saver.syncChanged(account) }
        }
        return LookBatchResult(pasted, written, failed)
    }
}

/**
 * What a look on a selection did: [pasted] the photos that got it as a recipe (undoable), [written] the files it was
 * written into, [failed] the files it could not be written into (changed on the server, no versions, offline).
 */
data class LookBatchResult(val pasted: PastedEdits, val written: Int, val failed: Int) {
    /** The photos that have the look now. */
    val edited: Int get() = pasted.count + written
}
