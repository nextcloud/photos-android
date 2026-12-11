/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.collage

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.core.domain.extras.CollageStyle
import com.nextcloud.photos.core.ui.CollageSource
import com.nextcloud.photos.feature.viewer.R
import com.nextcloud.photos.feature.viewer.film.FilmPictures
import kotlin.math.min

/** The collage editor for [source] (SPEC §8, as iOS §15.8.3), its pictures loaded with [pictures]. */
@Composable
fun CollageRoute(
    source: CollageSource,
    pictures: FilmPictures,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CollageViewModel = hiltViewModel(),
) {
    LaunchedEffect(source) { viewModel.load(source, pictures) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val shareTitle = stringResource(R.string.collage_share)
    val failed = stringResource(R.string.collage_failed)
    val savedText = stringResource(R.string.collage_saved)
    LaunchedEffect(state.message) {
        when (val message = state.message) {
            is CollageMessage.Share -> {
                val send = Intent(Intent.ACTION_SEND)
                    .setType(message.mimeType)
                    .putExtra(Intent.EXTRA_STREAM, message.uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                runCatching { context.startActivity(Intent.createChooser(send, shareTitle)) }
            }

            is CollageMessage.Saved -> snackbar.showSnackbar(savedText.format(message.folder))

            CollageMessage.Failed -> snackbar.showSnackbar(failed)

            null -> return@LaunchedEffect
        }
        viewModel.messageShown()
    }
    CollageScreen(
        state = state,
        actions = CollageActions(
            onClose = onClose,
            onStyle = viewModel::setStyle,
            onTheme = viewModel::setTheme,
            onFormat = viewModel::setFormat,
            onTitle = viewModel::setTitle,
            onTap = viewModel::tap,
            onShuffle = viewModel::shuffle,
            onRemove = viewModel::removePicked,
            onShare = viewModel::share,
            onSave = viewModel::saveToNextcloud,
        ),
        snackbar = snackbar,
        modifier = modifier,
    )
}

/** Layouts that keep faces in view, a title, themes and formats; tap two photos to swap them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollageScreen(
    state: CollageUiState,
    actions: CollageActions,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.collage_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onClose) {
                        Icon(Icons.Default.Close, stringResource(R.string.collage_close))
                    }
                },
                actions = { CollageToolbar(state, actions) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().padding(16.dp).fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (state.loading) {
                    CircularProgressIndicator()
                } else {
                    CollagePreview(state, actions.onTap)
                }
                if (state.swapping != null) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
                    ) {
                        Text(
                            stringResource(R.string.collage_swap_hint),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            CollageControls(state, actions)
        }
    }
}

@Composable
private fun CollageToolbar(state: CollageUiState, actions: CollageActions) {
    var options by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { share = true }, enabled = !state.working && state.items.isNotEmpty()) {
            Icon(Icons.Outlined.Share, stringResource(R.string.collage_share))
        }
        DropdownMenu(expanded = share, onDismissRequest = { share = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.collage_share_image)) }, onClick = {
                share = false
                actions.onShare(false)
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.collage_share_pdf)) }, onClick = {
                share = false
                actions.onShare(true)
            })
        }
    }
    IconButton(onClick = actions.onSave, enabled = !state.working && state.pictures.isNotEmpty()) {
        if (state.working) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        } else {
            Icon(Icons.Outlined.CloudUpload, stringResource(R.string.collage_save))
        }
    }
    Box {
        IconButton(onClick = { options = true }) {
            Icon(Icons.Default.MoreVert, stringResource(R.string.collage_options))
        }
        DropdownMenu(expanded = options, onDismissRequest = { options = false }) {
            CollageFormat.entries.forEach { format ->
                DropdownMenuItem(
                    text = { Text(stringResource(format.title())) },
                    leadingIcon = { RadioButton(selected = state.format == format, onClick = null) },
                    onClick = {
                        options = false
                        actions.onFormat(format)
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text(stringResource(R.string.collage_shuffle)) }, onClick = {
                options = false
                actions.onShuffle()
            })
            if (state.swapping != null && state.items.size > 1) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.collage_remove_photo)) },
                    leadingIcon = { Icon(Icons.Outlined.RemoveCircleOutline, contentDescription = null) },
                    onClick = {
                        options = false
                        actions.onRemove()
                    },
                )
            }
        }
    }
}

/** The collage scaled to fit, drawn by [CollageRenderer] as the export is. */
@Composable
private fun CollagePreview(state: CollageUiState, onTap: (Long) -> Unit) {
    val layout = state.layout
    val accent = MaterialTheme.colorScheme.primary.toArgb()
    val description = stringResource(R.string.collage_title)
    val tap by rememberUpdatedState(onTap)
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val maxWidth = with(density) { maxWidth.toPx() }
        val maxHeight = with(density) { maxHeight.toPx() }
        val scale = min(maxWidth / layout.canvasWidth, maxHeight / layout.canvasHeight).toFloat()
        val width = with(density) { (layout.canvasWidth * scale).toFloat().toDp() }
        val height = with(density) { (layout.canvasHeight * scale).toFloat().toDp() }
        Canvas(
            Modifier.size(width, height)
                .shadow(10.dp, RoundedCornerShape(4.dp))
                .semantics { contentDescription = description }
                .pointerInput(layout, scale) {
                    detectTapGestures { offset ->
                        CollageRenderer.cellAt(layout, offset.x / scale.toDouble(), offset.y / scale.toDouble())
                            ?.let { cell -> state.ids.getOrNull(cell.index)?.let(tap) }
                    }
                },
        ) {
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.save()
                native.scale(scale, scale)
                CollageRenderer.draw(
                    native,
                    layout,
                    state.ids,
                    state.pictures,
                    state.theme,
                    state.title,
                    state.subtitle,
                    state.swapping,
                    accent,
                )
                native.restore()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CollageControls(state: CollageUiState, actions: CollageActions) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            CollageStyle.entries.forEachIndexed { index, style ->
                SegmentedButton(
                    selected = state.style == style,
                    onClick = { actions.onStyle(style) },
                    shape = SegmentedButtonDefaults.itemShape(index, CollageStyle.entries.size),
                    label = { Text(stringResource(style.title()), maxLines = 1) },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = state.title,
                onValueChange = actions.onTitle,
                label = { Text(stringResource(R.string.collage_title_field)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            CollageTheme.entries.forEach { theme ->
                val selected = state.theme == theme
                val name = stringResource(theme.title())
                Box(
                    Modifier.size(28.dp)
                        .background(Color(theme.swatch), CircleShape)
                        .border(
                            if (selected) 3.dp else 1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            CircleShape,
                        )
                        .clickable { actions.onTheme(theme) }
                        .semantics {
                            contentDescription = name
                            this.selected = selected
                        },
                )
            }
        }
    }
}

private fun CollageStyle.title() = when (this) {
    CollageStyle.GRID -> R.string.collage_style_grid
    CollageStyle.MOSAIC -> R.string.collage_style_mosaic
    CollageStyle.POLAROID -> R.string.collage_style_prints
    CollageStyle.MAGAZINE -> R.string.collage_style_magazine
}

private fun CollageTheme.title() = when (this) {
    CollageTheme.CLASSIC -> R.string.collage_theme_classic
    CollageTheme.NIGHT -> R.string.collage_theme_night
    CollageTheme.PAPER -> R.string.collage_theme_paper
    CollageTheme.OCEAN -> R.string.collage_theme_ocean
}

private fun CollageFormat.title() = when (this) {
    CollageFormat.SQUARE -> R.string.collage_format_square
    CollageFormat.PORTRAIT -> R.string.collage_format_portrait
    CollageFormat.LANDSCAPE -> R.string.collage_format_landscape
    CollageFormat.STORY -> R.string.collage_format_story
}
