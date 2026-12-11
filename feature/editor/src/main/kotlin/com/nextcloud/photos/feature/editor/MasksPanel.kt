/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import com.nextcloud.photos.core.domain.editing.MaskAdjustment
import com.nextcloud.photos.core.domain.editing.MaskField
import com.nextcloud.photos.core.domain.editing.MaskTarget
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.editing.EditMasks
import com.nextcloud.photos.core.editing.RecipeRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * What each of [masks] covers on [source] (the picture before any edit), found off the main thread; a mask still being
 * looked for is missing. Segmentations are kept by [EditMasks], so adding a mask does not segment the others again.
 */
@Composable
internal fun rememberMaskLookups(source: Bitmap?, masks: List<MaskAdjustment>): Map<MaskKey, EditMasks.Lookup> {
    val keys = remember(masks) { masks.map { it.key }.toSet() }
    val lookups by produceState(emptyMap<MaskKey, EditMasks.Lookup>(), source, keys) {
        if (source == null || keys.isEmpty()) {
            value = emptyMap()
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            keys.associateWith { EditMasks.find(MaskAdjustment(it.target, it.inverted), source) }
        }
    }
    return lookups
}

/**
 * The Masks tool (as iOS `MasksPanel`): the photo's masks as chips, "Add Mask" (the kinds this device finds), and the
 * chosen mask's Invert, adjustments and Delete Mask. While the tool is open the chosen mask is tinted on the picture.
 */
@Composable
internal fun MasksPanel(state: EditorUiState, lookups: Map<MaskKey, EditMasks.Lookup>, actions: EditorActions) {
    var adding by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.edits.masks.forEachIndexed { index, mask ->
                FilterChip(
                    selected = index == state.selectedMask,
                    onClick = { actions.onChange { it.withSelectedMask(index) } },
                    label = { Text(maskTitle(mask)) },
                    leadingIcon = { Icon(mask.target.icon, contentDescription = null) },
                )
            }
        }
        Box {
            TextButton(onClick = { adding = true }, enabled = state.canAddMask) {
                Icon(Icons.Default.AddCircleOutline, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                Text(stringResource(R.string.editor_mask_add))
            }
            DropdownMenu(expanded = adding, onDismissRequest = { adding = false }) {
                MaskTarget.entries.filter { it in state.maskTargets }.forEach { target ->
                    DropdownMenuItem(
                        text = { Text(stringResource(target.title)) },
                        leadingIcon = { Icon(target.icon, contentDescription = null) },
                        onClick = {
                            adding = false
                            actions.onChange { it.addMask(target) }
                        },
                    )
                }
            }
        }
    }
    val mask = state.mask
    if (mask == null) {
        Text(
            stringResource(R.string.editor_mask_empty),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp),
        )
        return
    }
    missingNote(mask.target, lookups[mask.key])?.let { note ->
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 8.dp),
            )
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.editor_mask_invert), style = MaterialTheme.typography.labelLarge)
        Switch(
            checked = mask.inverted,
            onCheckedChange = { inverted -> actions.onChange { it.withMaskInverted(inverted) } },
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Box(Modifier.weight(1f))
        TextButton(onClick = { actions.onChange { it.deleteMask() } }) {
            Text(stringResource(R.string.editor_mask_delete), color = MaterialTheme.colorScheme.error)
        }
    }
    AdjustmentSliders(
        adjustments = MaskAdjustment.ADJUSTMENTS,
        selected = state.maskAdjustment,
        value = { mask[it] },
        onSelect = { adjustment -> actions.onChange { it.withMaskAdjustment(adjustment) } },
        onValue = { value -> actions.onDrag { it.withMaskValue(value) } },
        onValueFinished = actions.onDragEnd,
    )
}

/** Why the chosen mask changes nothing on this photo, or null while it covers something or is being looked for. */
@Composable
private fun missingNote(target: MaskTarget, lookup: EditMasks.Lookup?): String? = when (lookup) {
    EditMasks.Lookup.Unavailable -> stringResource(R.string.editor_mask_unavailable)

    EditMasks.Lookup.NotFound -> when (target) {
        MaskTarget.SUBJECT, MaskTarget.BACKGROUND -> stringResource(R.string.editor_mask_no_subject)
        MaskTarget.SKY -> stringResource(R.string.editor_mask_no_sky)
        MaskTarget.PEOPLE -> stringResource(R.string.editor_mask_no_people)
    }

    else -> null
}

/** A mask's chip: its kind, or "Not …" when inverted (as iOS). */
@Composable
internal fun maskTitle(mask: MaskAdjustment): String {
    val kind = stringResource(mask.target.title)
    return if (mask.inverted) stringResource(R.string.editor_mask_not, kind) else kind
}

private val MaskTarget.title: Int
    get() = when (this) {
        MaskTarget.SUBJECT -> R.string.editor_mask_subject
        MaskTarget.BACKGROUND -> R.string.editor_mask_background
        MaskTarget.SKY -> R.string.editor_mask_sky
        MaskTarget.PEOPLE -> R.string.editor_mask_people
    }

private val MaskTarget.icon: ImageVector
    get() = when (this) {
        MaskTarget.SUBJECT -> Icons.Default.Person
        MaskTarget.BACKGROUND -> Icons.Default.Landscape
        MaskTarget.SKY -> Icons.Default.Cloud
        MaskTarget.PEOPLE -> Icons.Default.Groups
    }

/** Opacity of the tint over the chosen mask (as iOS: red at 45 %). */
private const val TINT_ALPHA = 0.45
private const val TINT_RED = 0xFF
private const val TINT_GREEN = 0x26
private const val TINT_BLUE = 0x33
private const val BYTE = 0xFF
private const val ALPHA_SHIFT = 24
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8

/**
 * The masks of [lookups] where they lie on the picture shown: turned, straightened and mirrored as [edits], and cut to
 * [cut] (grey bitmaps, red the coverage). Made off the main thread.
 */
@Composable
internal fun rememberShownMasks(
    source: Bitmap,
    lookups: Map<MaskKey, EditMasks.Lookup>,
    edits: PhotoEdits,
    cut: Rect?,
): Map<MaskKey, Bitmap> {
    val shown by produceState(
        emptyMap<MaskKey, Bitmap>(),
        source,
        lookups,
        edits.rotation,
        edits.straighten,
        edits.flipped,
        cut,
    ) {
        val geometry = edits.withoutAdjustments()
        value = withContext(Dispatchers.Default) {
            lookups.mapNotNull { (key, lookup) ->
                val field = (lookup as? EditMasks.Lookup.Covers)?.field ?: return@mapNotNull null
                key to shownMask(field, source, geometry, cut)
            }.toMap()
        }
    }
    return shown
}

private fun shownMask(field: MaskField, source: Bitmap, geometry: PhotoEdits, cut: Rect?): Bitmap {
    val bitmap = EditMasks.bitmap(field)
    // The whole picture stays the whole picture.
    if (field.width == 1 && field.height == 1) return bitmap
    val sized = if (bitmap.width == source.width && bitmap.height == source.height) {
        bitmap
    } else {
        bitmap.scale(source.width, source.height)
    }
    val placed = RecipeRenderer.renderGeometry(sized, geometry, crop = false)
    return cut?.let { Bitmap.createBitmap(placed, it.left, it.top, it.width(), it.height()) } ?: placed
}

/** [mask] as a red tint where it covers (the chosen mask in the Masks tool), or null without one. */
@Composable
internal fun rememberMaskTint(mask: Bitmap?): ImageBitmap? {
    val tint by produceState<ImageBitmap?>(null, mask) {
        value = mask?.let {
            withContext(Dispatchers.Default) {
                val pixels = IntArray(it.width * it.height)
                it.getPixels(pixels, 0, it.width, 0, 0, it.width, it.height)
                for (index in pixels.indices) {
                    val alpha = ((pixels[index] shr RED_SHIFT and BYTE) * TINT_ALPHA).roundToInt()
                    pixels[index] = (alpha shl ALPHA_SHIFT) or (TINT_RED shl RED_SHIFT) or
                        (TINT_GREEN shl GREEN_SHIFT) or TINT_BLUE
                }
                Bitmap.createBitmap(pixels, it.width, it.height, Bitmap.Config.ARGB_8888).asImageBitmap()
            }
        }
    }
    return tint
}
