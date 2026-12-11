/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.stickers

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nextcloud.photos.feature.viewer.R
import com.nextcloud.photos.feature.viewer.film.FilmPictures
import kotlinx.coroutines.launch

/** "Make sticker" for the photo [fileId] (SPEC §8, as iOS §15.8.2). */
@Composable
fun StickerRoute(
    fileId: Long,
    pictures: FilmPictures,
    onClose: () -> Unit,
    viewModel: StickerViewModel = hiltViewModel(),
) {
    LaunchedEffect(fileId) { viewModel.load(fileId, pictures) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val shareTitle = stringResource(R.string.sticker_share)
    StickerScreen(
        state = state,
        actions = StickerActions(
            onClose = onClose,
            onStyle = viewModel::setStyle,
            onShare = {
                scope.launch {
                    val uri = viewModel.pngUri() ?: return@launch
                    val send = Intent(Intent.ACTION_SEND)
                        .setType(PNG)
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching { context.startActivity(Intent.createChooser(send, shareTitle)) }
                }
            },
            onCopy = {
                scope.launch {
                    val uri = viewModel.pngUri() ?: return@launch
                    clipboard.setClipEntry(ClipEntry(ClipData.newUri(context.contentResolver, shareTitle, uri)))
                }
            },
            onAdd = viewModel::addToBook,
        ),
    )
}

internal const val PNG = "image/png"

/** The sticker on a checkerboard, its style, and Share, Copy, Add to sticker book. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerScreen(state: StickerUiState, actions: StickerActions, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sticker_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onClose) {
                        Icon(Icons.Default.Close, stringResource(R.string.sticker_close))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(16.dp).fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Checkerboard(Modifier.fillMaxSize())
                when (state.progress) {
                    StickerProgress.LIFTING -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.sticker_lifting), modifier = Modifier.padding(top = 12.dp))
                    }

                    StickerProgress.READY -> state.sticker?.let {
                        StickerImage(it, Modifier.fillMaxSize().padding(16.dp))
                    }

                    StickerProgress.NO_SUBJECT -> Message(stringResource(R.string.sticker_no_subject))

                    StickerProgress.UNAVAILABLE -> Message(stringResource(R.string.sticker_unavailable))

                    StickerProgress.FAILED -> Message(stringResource(R.string.sticker_failed))
                }
            }
            if (state.progress == StickerProgress.READY || state.progress == StickerProgress.LIFTING) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StickerStyle.entries.forEach { style ->
                        FilterChip(
                            selected = state.style == style,
                            onClick = { actions.onStyle(style) },
                            label = { Text(stringResource(style.title())) },
                        )
                    }
                }
                val ready = state.sticker != null
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = actions.onShare, enabled = ready) { Text(stringResource(R.string.sticker_share)) }
                    OutlinedButton(onClick = actions.onCopy, enabled = ready) {
                        Text(stringResource(R.string.sticker_copy))
                    }
                    OutlinedButton(onClick = actions.onAdd, enabled = ready && !state.added) {
                        Text(stringResource(if (state.added) R.string.sticker_in_book else R.string.sticker_add))
                    }
                }
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(24.dp),
    )
}

@Composable
internal fun StickerImage(bitmap: Bitmap, modifier: Modifier = Modifier) {
    Image(bitmap.asImageBitmap(), contentDescription = stringResource(R.string.sticker_title), modifier = modifier)
}

/** The light and grey squares that show where a picture is transparent. */
@Composable
internal fun Checkerboard(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val square = 12.dp.toPx()
        val light = CHECK_LIGHT
        val dark = CHECK_DARK
        drawRect(light)
        var y = 0f
        var row = 0
        while (y < size.height) {
            var x = if (row % 2 == 0) 0f else square
            while (x < size.width) {
                drawRect(dark, Offset(x, y), Size(square, square))
                x += 2 * square
            }
            y += square
            row++
        }
    }
}

private val CHECK_LIGHT = Color(0xFFF2F2F2)
private val CHECK_DARK = Color(0xFFDDDDDD)

internal fun StickerStyle.title() = when (this) {
    StickerStyle.ORIGINAL -> R.string.sticker_style_cutout
    StickerStyle.OUTLINE -> R.string.sticker_style_outline
    StickerStyle.SHADOW -> R.string.sticker_style_shadow
    StickerStyle.COMIC -> R.string.sticker_style_comic
}
