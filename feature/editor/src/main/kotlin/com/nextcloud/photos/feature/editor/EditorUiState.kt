/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import com.nextcloud.photos.core.domain.editing.Adjustment
import com.nextcloud.photos.core.domain.editing.CropAspect
import com.nextcloud.photos.core.domain.editing.CropRect
import com.nextcloud.photos.core.domain.editing.EditGeometry
import com.nextcloud.photos.core.domain.editing.EditRecipe
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.model.MediaItem
import java.time.Instant

/** The editor's tools, in the order of iOS's tool bar (as far as this app has them). */
enum class EditorTool { ADJUST, CROP }

/**
 * The editor of one photo (SPEC §7.16, as iOS `EditorView`): the edit as it is being made, and the recipe it started
 * from. Every change is a function returning the new state, so the editor's rules are tested without a screen.
 *
 * @param saved the recipe stored for the photo when the editor opened (null: none); what the iOS app or a newer
 * version wrote beyond this app's tools is in it and is kept on save
 * @param newerFormat the stored recipe is of a newer format: it is not shown, and saving replaces it
 */
data class EditorUiState(
    val loaded: Boolean = false,
    val item: MediaItem? = null,
    val saved: EditRecipe? = null,
    val edits: PhotoEdits = PhotoEdits(),
    val tool: EditorTool = EditorTool.ADJUST,
    val adjustment: Adjustment = Adjustment.EXPOSURE,
    val newerFormat: Int? = null,
    /** The editor is done (saved, reverted or the photo is gone): the screen closes. */
    val closed: Boolean = false,
) {
    /** Something differs from the stored edit: Save does something. */
    val changed: Boolean get() = edits.normalized != (saved?.edits ?: PhotoEdits()).normalized

    /** There is an edit to revert: stored, of a newer format, or made now. */
    val canRevert: Boolean get() = saved != null || newerFormat != null || !edits.isIdentity

    fun withTool(tool: EditorTool) = copy(tool = tool)

    fun withAdjustment(adjustment: Adjustment) = copy(adjustment = adjustment)

    /** The chosen slider moved to [value]. */
    fun withValue(value: Double) = copy(edits = edits.with(adjustment, value))

    fun resetAdjustments() = copy(edits = edits.copy(adjustments = emptyMap()))

    fun rotated(clockwise: Boolean) = copy(edits = edits.rotated(clockwise))

    fun flipped() = copy(edits = edits.flipped())

    fun withStraighten(degrees: Double) =
        copy(edits = edits.copy(straighten = degrees.coerceIn(-PhotoEdits.MAX_STRAIGHTEN, PhotoEdits.MAX_STRAIGHTEN)))

    /**
     * A crop preset on a picture of [width] × [height] (the preview, after straighten, turns and mirror): the
     * largest area of its ratio in the middle, locked to the ratio (as iOS); Freeform unlocks; Original is the whole
     * picture.
     */
    fun withAspect(aspect: CropAspect, width: Double, height: Double): EditorUiState {
        val ratio = aspect.pixelAspect(width, height)
        val crop = when {
            aspect == CropAspect.FREE -> edits.crop ?: EditGeometry.cropArea(edits, width, height)
            ratio == null -> null
            else -> CropRect.centered(ratio, width, height).takeUnless { it.isFull }
        }
        return copy(edits = edits.copy(aspect = aspect, crop = crop, aspectLocked = aspect != CropAspect.FREE))
    }

    /** The crop frame was dragged to [crop]. */
    fun withCrop(crop: CropRect) = copy(edits = edits.copy(crop = crop.takeUnless { it.isFull }))

    /** Crop, turns, straighten and mirror back to the original. */
    fun resetGeometry() = copy(edits = edits.withoutGeometry())

    /**
     * The recipe to store: the one the photo had (so what this app does not know stays) with this edit, made at
     * [now]; a new one names the original.
     */
    fun recipe(now: Instant): EditRecipe {
        val base = saved ?: EditRecipe(
            original = item?.let { EditRecipe.Original(it.name, it.etag, it.width, it.height) },
        )
        return base.edited(edits, now)
    }
}
