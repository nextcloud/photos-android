/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import com.nextcloud.photos.core.domain.editing.Adjustment
import com.nextcloud.photos.core.domain.editing.BandAdjustment
import com.nextcloud.photos.core.domain.editing.BuiltInPreset
import com.nextcloud.photos.core.domain.editing.ColorBand
import com.nextcloud.photos.core.domain.editing.ColorMixer
import com.nextcloud.photos.core.domain.editing.CropAspect
import com.nextcloud.photos.core.domain.editing.CropRect
import com.nextcloud.photos.core.domain.editing.CurveChannel
import com.nextcloud.photos.core.domain.editing.EditGeometry
import com.nextcloud.photos.core.domain.editing.EditPreset
import com.nextcloud.photos.core.domain.editing.EditRecipe
import com.nextcloud.photos.core.domain.editing.MaskAdjustment
import com.nextcloud.photos.core.domain.editing.MaskTarget
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.domain.editing.PhotoFilter
import com.nextcloud.photos.core.domain.editing.RetouchStroke
import com.nextcloud.photos.core.domain.editing.ToneCurve
import com.nextcloud.photos.core.editing.SaveProblem
import com.nextcloud.photos.core.model.MediaItem
import java.time.Instant

/** What the editor asks before it changes the photo's file (as iOS's confirmation dialogs). */
enum class FileQuestion { OVERWRITE, APPLY_TO_FILE, RESTORE }

/** What the editor waits for. */
enum class EditorWork { SAVING, RESTORING }

/** The editor's tools, in the order of iOS's tool bar (as far as this app has them). */
enum class EditorTool { ADJUST, CROP, ERASE, PRESETS, FILTERS, CURVES, COLOR, MASKS }

/**
 * The Erase tool's own state (as iOS `RemoveToolModel`): a removal is being filled in ([working]), a tap found nothing
 * to pick, and the people in the background found when the tool opened.
 */
data class EraseState(
    val working: Boolean = false,
    val nothingToPick: Boolean = false,
    val suggestions: List<RetouchStroke> = emptyList(),
    val lookedForSuggestions: Boolean = false,
)

/** One step of the editor's undo and redo (as iOS `EditorState`): the edit and the look of a preset applied with it. */
data class EditStep(val edits: PhotoEdits, val look: EditRecipe?)

/**
 * The editor's undo and redo (as iOS `EditorView`'s `history` and `future`): every change of the edit is a step,
 * removed objects and masks too; a slider moved or a frame or curve point dragged is one step until it is let go
 * ([dragging]).
 */
data class EditHistory(
    val undo: List<EditStep> = emptyList(),
    val redo: List<EditStep> = emptyList(),
    val dragging: Boolean = false,
)

/**
 * The editor of one photo (SPEC §7.16, as iOS `EditorView`): the edit as it is being made, and the recipe it started
 * from. Every change is a function returning the new state, so the editor's rules are tested without a screen.
 *
 * @param saved the recipe stored for the photo when the editor opened (null: none); what the iOS app or a newer
 * version wrote beyond this app's tools is in it and is kept on save
 * @param newerFormat the stored recipe is of a newer format: it is not shown, and saving replaces it
 * @param look the look of the preset applied last: what it has beyond [edits] (auto-enhance of the iOS app) goes
 * into the recipe with it
 * @param userPresets the user's own presets, newest first (shared with the iOS app)
 * @param selectedMask the mask shown and changed in the Masks tool (an index of the edit's masks)
 * @param maskTargets the kinds of masks this device finds (no subject or people without ML Kit)
 * @param brushSize the Erase tool's brush: half its width as a fraction of the photo's shorter side
 * @param history the steps Undo and Redo go back and forth through
 */
@Suppress("TooManyFunctions") // one change per control of the editor
data class EditorUiState(
    val loaded: Boolean = false,
    val item: MediaItem? = null,
    val saved: EditRecipe? = null,
    val edits: PhotoEdits = PhotoEdits(),
    val tool: EditorTool = EditorTool.ADJUST,
    val adjustment: Adjustment = Adjustment.EXPOSURE,
    val newerFormat: Int? = null,
    val look: EditRecipe? = null,
    val curveChannel: CurveChannel = CurveChannel.RGB,
    val colorBand: ColorBand = ColorBand.RED,
    val userPresets: List<EditPreset> = emptyList(),
    val selectedMask: Int? = null,
    val maskAdjustment: Adjustment = Adjustment.EXPOSURE,
    val maskTargets: Set<MaskTarget> = MaskTarget.entries.toSet(),
    val brushSize: Double = EraseTool.DEFAULT_BRUSH,
    val erase: EraseState = EraseState(),
    val history: EditHistory = EditHistory(),
    /** The look Copy Edits took (here or in the grid): Paste Edits offers it. */
    val copiedLook: EditRecipe? = null,
    /** "Apply Edits to the File" is on: Done writes the edit into the file (as iOS, off by default). */
    val applyToFile: Boolean = false,
    /** Why the file cannot be replaced by the edited picture (null: it can; then Overwrite Original is offered). */
    val overwriteProblem: SaveProblem? = SaveProblem.READ_ONLY,
    /** The file has an original kept as a named version: Restore Original is offered. */
    val keptOriginal: Boolean = false,
    /** Rendering and uploading, or restoring: the editor waits. */
    val working: EditorWork? = null,
    /** Saving the edited picture as a file failed: shown until dismissed. */
    val problem: SaveProblem? = null,
    /** The editor is done (saved, reverted or the photo is gone): the screen closes. */
    val closed: Boolean = false,
) {
    /** Something differs from the stored edit: Save does something, and Cancel asks first. */
    val changed: Boolean get() = edits.normalized != (saved?.edits ?: PhotoEdits()).normalized || look != null

    /** Done writes the edit into the file instead of a recipe. */
    val writesFile: Boolean get() = applyToFile && overwriteProblem == null && !edits.isIdentity

    /** The presets to offer: the built-in ones whose masks this device finds, then the user's. */
    val presets: List<EditPreset>
        get() = BuiltInPreset.entries.filter { maskTargets.containsAll(it.segmentations) }.map { it.preset } +
            userPresets

    /**
     * The current look can be kept as a preset or copied (Copy Edits): it changes something besides the crop, turns
     * and removed objects.
     */
    val canSavePreset: Boolean get() = recipe(Instant.EPOCH).hasLook

    /** There is an edit to revert: stored, of a newer format, or made now. */
    val canRevert: Boolean get() = saved != null || newerFormat != null || !edits.isIdentity

    /** What Undo and Redo go back to. */
    val step: EditStep get() = EditStep(edits, look)

    /** Undo does something (not while a removal is being filled in: it is added when it is done). */
    val canUndo: Boolean get() = history.undo.isNotEmpty() && !erase.working

    val canRedo: Boolean get() = history.redo.isNotEmpty() && !erase.working

    /**
     * This state after [change], with the edit as it was before as a step to undo when the change changed it (as iOS:
     * a new step clears Redo). [continuous] changes (a slider moving, a frame or point dragged) after the first one
     * of the same drag add no step of their own: the drag is one step until [endDrag].
     */
    fun then(continuous: Boolean = false, change: (EditorUiState) -> EditorUiState): EditorUiState {
        val next = change(this)
        if (next.step == step) return next
        val joins = continuous && history.dragging && history.undo.isNotEmpty()
        return next.copy(
            history = EditHistory(
                undo = if (joins) history.undo else history.undo + step,
                redo = emptyList(),
                dragging = continuous,
            ),
        )
    }

    /** A slider, frame or curve point was let go: the next change is a step of its own. */
    fun endDrag() = if (history.dragging) copy(history = history.copy(dragging = false)) else this

    /** Back to the edit before the last step; Redo brings it back. */
    fun undo(): EditorUiState {
        if (!canUndo) return this
        val previous = history.undo.last()
        return restored(previous).copy(history = EditHistory(history.undo.dropLast(1), history.redo + step))
    }

    /** The step Undo took back, again. */
    fun redo(): EditorUiState {
        if (!canRedo) return this
        val next = history.redo.last()
        return restored(next).copy(history = EditHistory(history.undo + step, history.redo.dropLast(1)))
    }

    /** [step]'s edit; the chosen mask stays chosen while it is there. */
    private fun restored(step: EditStep): EditorUiState {
        val masks = step.edits.masks
        val mask = when {
            masks.isEmpty() -> null
            selectedMask != null && selectedMask in masks.indices -> selectedMask
            else -> masks.lastIndex
        }
        return copy(
            edits = step.edits,
            look = step.look,
            selectedMask = mask,
            erase = erase.copy(nothingToPick = false),
        )
    }

    fun withTool(tool: EditorTool) = copy(tool = tool)

    fun withAdjustment(adjustment: Adjustment) = copy(adjustment = adjustment)

    /** The chosen slider moved to [value]. */
    fun withValue(value: Double) = copy(edits = edits.with(adjustment, value))

    /** Auto-enhance on or off (as iOS's toggle at the top of Adjust). */
    fun withAutoEnhance(on: Boolean) = copy(edits = edits.copy(autoEnhance = on))

    fun resetAdjustments() = copy(edits = edits.copy(adjustments = emptyMap()))

    /** A filter (iOS's Filters tool); [PhotoFilter.NONE] removes it. */
    fun withFilter(filter: PhotoFilter) = copy(edits = edits.copy(filter = filter))

    /** The look of [preset] replaces this edit's: crop, turns and mirror stay (as iOS `apply(look:)`). */
    fun withPreset(preset: EditPreset): EditorUiState = withLook(preset.recipe)

    /**
     * The look of [recipe] (a preset, Paste Edits) replaces this edit's: crop, turns, mirror and removed objects stay
     * (as iOS `apply(look:)`, one step to undo).
     */
    fun withLook(recipe: EditRecipe): EditorUiState {
        val next = edits.withLookOf(recipe.edits)
        return copy(edits = next, look = recipe.look, selectedMask = if (next.masks.isEmpty()) null else 0)
    }

    /** The mask chosen in the Masks tool, if any. */
    val mask: MaskAdjustment? get() = selectedMask?.let { edits.masks.getOrNull(it) }

    /** Another mask can be added (at most [MaskAdjustment.MAXIMUM], as iOS). */
    val canAddMask: Boolean get() = edits.masks.size < MaskAdjustment.MAXIMUM

    fun withSelectedMask(index: Int) = copy(selectedMask = index.takeIf { it in edits.masks.indices })

    /** A new mask of [target], with a visible change to start with, chosen (as iOS's "Add Mask"). */
    fun addMask(target: MaskTarget): EditorUiState {
        if (!canAddMask) return this
        val masks = edits.masks + MaskAdjustment.started(target)
        return copy(
            edits = edits.copy(masks = masks),
            selectedMask = masks.lastIndex,
            maskAdjustment = Adjustment.EXPOSURE,
        )
    }

    fun withMaskAdjustment(adjustment: Adjustment) = copy(maskAdjustment = adjustment)

    /** The chosen mask's chosen slider moved to [value]. */
    fun withMaskValue(value: Double) = changeMask { it.with(maskAdjustment, value) }

    /** The chosen mask adjusts everything but its part ("Invert"). */
    fun withMaskInverted(inverted: Boolean) = changeMask { it.copy(inverted = inverted) }

    /** Removes the chosen mask; the one after it (or before) is chosen. */
    fun deleteMask(): EditorUiState {
        val index = selectedMask?.takeIf { it in edits.masks.indices } ?: return this
        val masks = edits.masks.filterIndexed { i, _ -> i != index }
        return copy(
            edits = edits.copy(masks = masks),
            selectedMask = if (masks.isEmpty()) null else minOf(index, masks.lastIndex),
        )
    }

    private fun changeMask(change: (MaskAdjustment) -> MaskAdjustment): EditorUiState {
        val index = selectedMask?.takeIf { it in edits.masks.indices } ?: return this
        return copy(
            edits = edits.copy(
                masks = edits.masks.mapIndexed { i, mask ->
                    if (i ==
                        index
                    ) {
                        change(mask)
                    } else {
                        mask
                    }
                },
            ),
        )
    }

    fun withBrushSize(size: Double) =
        copy(brushSize = size.coerceIn(EraseTool.BRUSH_SIZES.start, EraseTool.BRUSH_SIZES.endInclusive))

    /** A removal is being filled in: the picture waits (a spinner), the hint comes back. */
    fun erasing() = copy(erase = erase.copy(working = true, nothingToPick = false))

    /** [strokes] were filled in and are added to the edit (one change). */
    fun erased(strokes: List<RetouchStroke>) = copy(
        edits = edits.copy(retouch = edits.retouch + strokes),
        erase = erase.copy(working = false, nothingToPick = false),
    )

    /** The people in the background still to offer: those not erased (an Undo offers them again). */
    val suggestions: List<RetouchStroke> get() = erase.suggestions.filter { it !in edits.retouch }

    /** A tap found no object: "Nothing to pick here. Brush over what you want to erase." */
    fun nothingToPick() = copy(erase = erase.copy(working = false, nothingToPick = true))

    /** The people in the background to offer (found once when the tool opens). */
    fun withSuggestions(strokes: List<RetouchStroke>) =
        copy(erase = erase.copy(suggestions = strokes, lookedForSuggestions = true))

    /** Brings back everything that was erased ("Restore All", as iOS). */
    fun restoreAll() = copy(edits = edits.copy(retouch = emptyList()), erase = erase.copy(nothingToPick = false))

    fun withCurveChannel(channel: CurveChannel) = copy(curveChannel = channel)

    /** The shown channel's curve changed. */
    fun withCurve(curve: ToneCurve) = copy(edits = edits.copy(curves = edits.curves.with(curveChannel, curve)))

    fun resetCurve() = withCurve(ToneCurve.IDENTITY)

    fun withColorBand(band: ColorBand) = copy(colorBand = band)

    /** The chosen colour range changed. */
    fun withBand(adjustment: BandAdjustment) =
        copy(edits = edits.copy(colorMixer = edits.colorMixer.with(colorBand, adjustment.clamped())))

    fun resetColors() = copy(edits = edits.copy(colorMixer = ColorMixer()))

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
    fun resetGeometry() = copy(edits = edits.withoutGeometryChanges())

    /**
     * The recipe to store: the one the photo had (so what this app does not know stays) with this edit, made at
     * [now]; a new one names the original.
     */
    fun recipe(now: Instant): EditRecipe {
        val base = saved ?: EditRecipe(
            original = item?.let { EditRecipe.Original(it.name, it.etag, it.width, it.height) },
        )
        return (look?.let(base::withLook) ?: base).edited(edits, now)
    }
}
