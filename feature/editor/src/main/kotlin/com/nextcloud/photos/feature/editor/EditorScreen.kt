/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.domain.editing.Adjustment
import com.nextcloud.photos.core.domain.editing.CropAspect
import com.nextcloud.photos.core.domain.editing.EditGeometry
import com.nextcloud.photos.core.domain.editing.EditPreset
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.editing.EditMasks
import com.nextcloud.photos.core.model.MediaItem
import kotlin.math.roundToInt

/**
 * The picture the editor works on (the 1024 or a larger preview, or a copy kept offline): provided by the app, which
 * has the image loader. Null when it cannot be loaded.
 */
fun interface EditorImages {
    suspend fun load(item: MediaItem): Bitmap?
}

/** What the editor's controls do; the screen itself keeps no state but the open menu and dialog. */
data class EditorActions(
    val onChange: ((EditorUiState) -> EditorUiState) -> Unit = {},
    /** A change while a slider moves or something is dragged; [onDragEnd] when it is let go (one step to undo). */
    val onDrag: ((EditorUiState) -> EditorUiState) -> Unit = onChange,
    val onDragEnd: () -> Unit = {},
    val onUndo: () -> Unit = {},
    val onRedo: () -> Unit = {},
    val onCopyEdits: () -> Unit = {},
    val onPasteEdits: () -> Unit = {},
    val onDone: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onRevert: () -> Unit = {},
    val onSavePreset: (String) -> Unit = {},
    val onDeletePreset: (EditPreset) -> Unit = {},
    val onSaveCopy: () -> Unit = {},
    val onOverwrite: () -> Unit = {},
    val onApplyToFile: (Boolean) -> Unit = {},
    val onRestoreOriginal: () -> Unit = {},
    val onDismissProblem: () -> Unit = {},
)

/** The photo editor (SPEC §7.16) for [fileId], over the viewer; closes itself when saved, reverted or cancelled. */
@Composable
fun EditorRoute(
    fileId: Long,
    images: EditorImages,
    onClose: () -> Unit,
    viewModel: EditorViewModel = hiltViewModel<EditorViewModel, EditorViewModel.Factory> { it.create(fileId) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.closed) { if (state.closed) onClose() }
    val item = state.item
    val source by produceState<SourceState>(SourceState.Loading, item?.fileId, item?.etag) {
        value =
            if (item == null) SourceState.Loading else images.load(item)?.let(SourceState::Loaded) ?: SourceState.Failed
    }
    EditorContent(
        state = state,
        source = source,
        actions = EditorActions(
            onChange = viewModel::update,
            onDrag = viewModel::drag,
            onDragEnd = viewModel::endDrag,
            onUndo = viewModel::undo,
            onRedo = viewModel::redo,
            onCopyEdits = viewModel::copyEdits,
            onPasteEdits = viewModel::pasteEdits,
            onDone = viewModel::save,
            onCancel = onClose,
            onRevert = viewModel::revert,
            onSavePreset = viewModel::savePreset,
            onDeletePreset = viewModel::deletePreset,
            onSaveCopy = viewModel::saveCopy,
            onOverwrite = viewModel::overwrite,
            onApplyToFile = viewModel::setApplyToFile,
            onRestoreOriginal = viewModel::restoreOriginal,
            onDismissProblem = viewModel::dismissProblem,
        ),
    )
}

/** The editor's picture while it loads, once loaded, or when it could not be loaded. */
sealed interface SourceState {
    data object Loading : SourceState

    data class Loaded(val bitmap: Bitmap) : SourceState

    data object Failed : SourceState
}

@Composable
fun EditorContent(state: EditorUiState, source: SourceState, actions: EditorActions, modifier: Modifier = Modifier) {
    var confirmRevert by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var fileQuestion by rememberSaveable { mutableStateOf<FileQuestion?>(null) }
    // Leaving with changes that are not saved asks first (Cancel and Back), as the system Photos apps do.
    val close = { if (state.changed) confirmDiscard = true else actions.onCancel() }
    BackHandler(enabled = state.changed) { confirmDiscard = true }
    EditorKeys(state, actions)
    // The picture with the removed objects filled in: what every other edit and the masks start from.
    val base = (source as? SourceState.Loaded)?.bitmap
    val bitmap = rememberRetouched(base, state.edits)
    val eraser = rememberEraseController(base, state, actions.onChange)
    // What each mask covers, found on the picture before any other edit (it does not change while sliders move).
    val maskLookups = rememberMaskLookups(bitmap, state.edits.masks)
    val enhanced = rememberAutoEnhanced(bitmap, state.edits.autoEnhance)
    Scaffold(
        modifier = modifier,
        containerColor = Color.Black,
        contentColor = Color.White,
        topBar = {
            EditorTopBar(state, actions, onCancel = close, onRevert = { confirmRevert = true }) { fileQuestion = it }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            state.newerFormat?.let {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(R.string.editor_newer_format),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp, 8.dp),
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                when (source) {
                    SourceState.Loading -> CircularProgressIndicator()

                    SourceState.Failed -> Text(stringResource(R.string.editor_load_failed))

                    is SourceState.Loaded -> EditPreview(
                        // Auto-enhance is worked out once, before the shaders (the preview's own edits leave it out).
                        source = enhanced ?: bitmap ?: source.bitmap,
                        edits = state.edits.copy(autoEnhance = false),
                        cropping = state.tool == EditorTool.CROP,
                        maskLookups = maskLookups,
                        highlightedMask = state.mask?.key?.takeIf { state.tool == EditorTool.MASKS },
                        onCrop = { crop -> actions.onDrag { it.withCrop(crop) } },
                        onCropEnd = actions.onDragEnd,
                        modifier = Modifier.fillMaxSize(),
                        overlay = eraser?.takeIf { state.tool == EditorTool.ERASE }?.let { controller ->
                            { EraseCanvas(state, source.bitmap, controller, Modifier.fillMaxSize()) }
                        },
                    )
                }
            }
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    ToolPanel(state, bitmap, maskLookups, eraser, actions)
                    ToolBar(state.tool) { tool -> actions.onChange { it.withTool(tool) } }
                }
            }
        }
    }
    FileDialogs(state, actions, fileQuestion) { fileQuestion = null }
    state.working?.let { WorkingOverlay(it) }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.editor_discard_title)) },
            text = { Text(stringResource(R.string.editor_discard_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    actions.onCancel()
                }) { Text(stringResource(R.string.editor_discard)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.editor_keep_editing)) }
            },
        )
    }
    if (confirmRevert) {
        AlertDialog(
            onDismissRequest = { confirmRevert = false },
            title = { Text(stringResource(R.string.editor_revert_title)) },
            text = { Text(stringResource(R.string.editor_revert_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRevert = false
                    actions.onRevert()
                }) { Text(stringResource(R.string.editor_revert_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRevert = false }) { Text(stringResource(R.string.editor_cancel)) }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorTopBar(
    state: EditorUiState,
    actions: EditorActions,
    onCancel: () -> Unit,
    onRevert: () -> Unit,
    onAsk: (FileQuestion) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text(stringResource(R.string.editor_title)) },
        navigationIcon = {
            IconButton(onClick = onCancel) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.editor_cancel))
            }
        },
        actions = {
            if (state.item != null) {
                val idle = state.working == null
                IconButton(onClick = actions.onUndo, enabled = state.canUndo && idle) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = stringResource(R.string.editor_undo))
                }
                IconButton(onClick = actions.onRedo, enabled = state.canRedo && idle) {
                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = stringResource(R.string.editor_redo))
                }
                IconButton(onClick = { menu = true }, enabled = state.working == null) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.editor_more))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    LookMenuItems(state, actions) { menu = false }
                    FileMenuItems(state, actions, close = { menu = false }, onAsk = onAsk)
                    if (state.canRevert) {
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.editor_revert)) },
                            onClick = {
                                menu = false
                                onRevert()
                            },
                        )
                    }
                }
            }
            TextButton(
                onClick = actions.onDone,
                enabled = state.loaded && state.item != null && state.working == null,
            ) {
                Text(stringResource(R.string.editor_done))
            }
        },
    )
}

/** The controls of the chosen tool. */
@Composable
private fun ToolPanel(
    state: EditorUiState,
    bitmap: Bitmap?,
    maskLookups: Map<MaskKey, EditMasks.Lookup>,
    eraser: EraseController?,
    actions: EditorActions,
) {
    when (state.tool) {
        EditorTool.ADJUST -> AdjustPanel(state.edits, state.adjustment, actions)
        EditorTool.CROP -> CropPanel(state.edits, bitmap, actions)
        EditorTool.ERASE -> ErasePanel(state, eraser, actions)
        EditorTool.PRESETS -> PresetsPanel(state, bitmap, actions)
        EditorTool.FILTERS -> FiltersPanel(state.edits, bitmap, actions)
        EditorTool.CURVES -> CurvesPanel(state.edits.curves, state.curveChannel, actions)
        EditorTool.COLOR -> ColorPanel(state.edits.colorMixer, state.colorBand, actions)
        EditorTool.MASKS -> MasksPanel(state, maskLookups, actions)
    }
}

/**
 * The Adjust tool (iOS's order): Auto-enhance, then a chip per adjustment and the chosen one's slider below.
 */
@Composable
private fun AdjustPanel(edits: PhotoEdits, selected: Adjustment, actions: EditorActions) {
    val autoTitle = stringResource(R.string.editor_auto_enhance)
    FilterChip(
        selected = edits.autoEnhance,
        onClick = { actions.onChange { it.withAutoEnhance(!edits.autoEnhance) } },
        label = { Text(autoTitle) },
        leadingIcon = { Icon(Icons.Default.AutoFixHigh, contentDescription = null) },
        modifier = Modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(edits.autoEnhance)
        },
    )
    AdjustmentSliders(
        adjustments = ADJUSTMENT_ORDER,
        selected = selected,
        value = { edits[it] },
        onSelect = { adjustment -> actions.onChange { it.withAdjustment(adjustment) } },
        onValue = { value -> actions.onDrag { it.withValue(value) } },
        onValueFinished = actions.onDragEnd,
    )
}

/** A chip per adjustment of [adjustments] and the [selected] one's slider, its change and a reset button. */
@Composable
internal fun AdjustmentSliders(
    adjustments: List<Adjustment>,
    selected: Adjustment,
    value: (Adjustment) -> Double,
    onSelect: (Adjustment) -> Unit,
    onValue: (Double) -> Unit,
    onValueFinished: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        adjustments.forEach { adjustment ->
            FilterChip(
                selected = adjustment == selected,
                onClick = { onSelect(adjustment) },
                label = { Text(stringResource(adjustment.title)) },
            )
        }
    }
    val title = stringResource(selected.title)
    val current = value(selected)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Slider(
            value = current.toFloat(),
            onValueChange = { onValue(it.toDouble()) },
            onValueChangeFinished = onValueFinished,
            valueRange = selected.min.toFloat()..selected.max.toFloat(),
            modifier = Modifier.weight(1f),
        )
        Text(
            formatDelta(current - selected.neutral),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.widthIn(min = 48.dp).padding(start = 8.dp),
        )
        IconButton(
            onClick = {
                onValue(selected.neutral)
                onValueFinished()
            },
            enabled = current != selected.neutral,
        ) {
            Icon(Icons.Default.RestartAlt, contentDescription = stringResource(R.string.editor_reset_adjustment, title))
        }
    }
}

/** Turns, mirror, aspect presets and straighten (iOS's crop tool); the frame is dragged on the picture. */
@Composable
private fun CropPanel(edits: PhotoEdits, source: Bitmap?, actions: EditorActions) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { actions.onChange { it.rotated(clockwise = false) } }) {
            Icon(Icons.AutoMirrored.Filled.RotateLeft, contentDescription = stringResource(R.string.editor_rotate_left))
        }
        IconButton(onClick = { actions.onChange { it.rotated(clockwise = true) } }) {
            Icon(
                Icons.AutoMirrored.Filled.RotateRight,
                contentDescription = stringResource(R.string.editor_rotate_right),
            )
        }
        IconButton(onClick = { actions.onChange { it.flipped() } }) {
            Icon(Icons.Default.Flip, contentDescription = stringResource(R.string.editor_flip))
        }
        TextButton(onClick = { actions.onChange { it.resetGeometry() } }, enabled = edits.changesGeometry) {
            Text(stringResource(R.string.editor_reset))
        }
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CropAspect.entries.forEach { aspect ->
            FilterChip(
                selected = edits.aspect == aspect,
                onClick = {
                    // Ratios refer to the picture as it is turned and straightened (4:3 on landscape, 3:4 on portrait).
                    val (width, height) = source?.let { EditGeometry.uncroppedSize(it.width, it.height, edits) }
                        ?: (1.0 to 1.0)
                    actions.onChange { it.withAspect(aspect, width, height) }
                },
                label = { Text(aspectTitle(aspect)) },
            )
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.editor_straighten), style = MaterialTheme.typography.labelLarge)
        Slider(
            value = edits.straighten.toFloat(),
            onValueChange = { value -> actions.onDrag { it.withStraighten(value.toDouble()) } },
            onValueChangeFinished = actions.onDragEnd,
            valueRange = -PhotoEdits.MAX_STRAIGHTEN.toFloat()..PhotoEdits.MAX_STRAIGHTEN.toFloat(),
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        Text(
            stringResource(
                R.string.editor_degrees,
                String.format(LocalConfiguration.current.locales[0], "%.1f", edits.straighten),
            ),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.widthIn(min = 48.dp),
        )
    }
}

@Composable
private fun aspectTitle(aspect: CropAspect): String = when (aspect) {
    CropAspect.FREE -> stringResource(R.string.editor_aspect_free)

    CropAspect.ORIGINAL -> stringResource(R.string.editor_aspect_original)

    CropAspect.SQUARE -> stringResource(R.string.editor_aspect_square)

    // Ratios read the same in every language (as iOS).
    else -> aspect.key
}

/** The sliders in iOS's order (EditorView's Adjust tool). */
private val ADJUSTMENT_ORDER = listOf(
    Adjustment.EXPOSURE,
    Adjustment.BRIGHTNESS,
    Adjustment.CONTRAST,
    Adjustment.HIGHLIGHTS,
    Adjustment.SHADOWS,
    Adjustment.SATURATION,
    Adjustment.VIBRANCE,
    Adjustment.WARMTH,
    Adjustment.TINT,
    Adjustment.SHARPNESS,
    Adjustment.VIGNETTE,
    Adjustment.NOISE_REDUCTION,
    Adjustment.COLOR_NOISE_REDUCTION,
)

internal val Adjustment.title: Int
    get() = when (this) {
        Adjustment.EXPOSURE -> R.string.editor_exposure
        Adjustment.BRIGHTNESS -> R.string.editor_brightness
        Adjustment.CONTRAST -> R.string.editor_contrast
        Adjustment.HIGHLIGHTS -> R.string.editor_highlights
        Adjustment.SHADOWS -> R.string.editor_shadows
        Adjustment.SATURATION -> R.string.editor_saturation
        Adjustment.VIBRANCE -> R.string.editor_vibrance
        Adjustment.WARMTH -> R.string.editor_warmth
        Adjustment.TINT -> R.string.editor_tint
        Adjustment.SHARPNESS -> R.string.editor_sharpness
        Adjustment.VIGNETTE -> R.string.editor_vignette
        Adjustment.NOISE_REDUCTION -> R.string.editor_noise_reduction
        Adjustment.COLOR_NOISE_REDUCTION -> R.string.editor_color_noise
    }

/** A slider's change from unchanged, in hundredths, with its sign: "+40", "−15", "0". */
internal fun formatDelta(delta: Double): String {
    val value = (delta * PERCENT).roundToInt()
    return when {
        value > 0 -> "+$value"
        value < 0 -> "−${-value}"
        else -> "0"
    }
}

private const val PERCENT = 100
