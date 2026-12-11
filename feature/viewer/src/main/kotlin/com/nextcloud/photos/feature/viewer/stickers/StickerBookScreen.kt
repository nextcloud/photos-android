/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.stickers

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.extras.Sticker
import com.nextcloud.photos.core.data.extras.StickerBook
import com.nextcloud.photos.core.designsystem.StateMessage
import com.nextcloud.photos.feature.viewer.R
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/** A sticker of the book with its file. */
data class BookSticker(val sticker: Sticker, val file: File)

/** The sticker book of the account shown (SPEC §8, as iOS `StickerBook`). */
@HiltViewModel
class StickerBookViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val book: StickerBook,
) : ViewModel() {
    val stickers: StateFlow<List<BookSticker>?> = accounts.currentAccount.flatMapLatest { account ->
        if (account == null) {
            flowOf(emptyList())
        } else {
            flow {
                book.stickers(account.id).collect { list ->
                    emit(list.map { BookSticker(it, book.file(account.id, it)) })
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun delete(sticker: Sticker) {
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            book.remove(account.id, setOf(sticker.id))
        }
    }

    fun uri(sticker: BookSticker): Uri =
        FileProvider.getUriForFile(context, context.packageName + PROVIDER_SUFFIX, sticker.file)

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val PROVIDER_SUFFIX = ".files"
    }
}

/** Collections › Stickers: the stickers made in the app, people's packs first; long press for Share, Copy, Delete. */
@Composable
fun StickerBookRoute(onBack: () -> Unit, viewModel: StickerBookViewModel = hiltViewModel()) {
    val stickers by viewModel.stickers.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val title = stringResource(R.string.sticker_title)
    StickerBookScreen(
        stickers = stickers,
        onBack = onBack,
        onShare = { sticker ->
            val send = Intent(Intent.ACTION_SEND)
                .setType(PNG)
                .putExtra(Intent.EXTRA_STREAM, viewModel.uri(sticker))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { context.startActivity(Intent.createChooser(send, title)) }
        },
        onCopy = { sticker ->
            scope.launch {
                clipboard.setClipEntry(
                    ClipEntry(ClipData.newUri(context.contentResolver, title, viewModel.uri(sticker))),
                )
            }
        },
        onDelete = { viewModel.delete(it.sticker) },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun StickerBookScreen(
    stickers: List<BookSticker>?,
    onBack: () -> Unit,
    onShare: (BookSticker) -> Unit,
    onCopy: (BookSticker) -> Unit,
    onDelete: (BookSticker) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sticker_book)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.sticker_back))
                    }
                },
            )
        },
    ) { padding ->
        if (stickers != null && stickers.isEmpty()) {
            StateMessage(
                icon = Icons.Outlined.EmojiEmotions,
                title = stringResource(R.string.sticker_book_empty),
                message = stringResource(R.string.sticker_book_empty_message),
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        // People's packs first (by the person), then the others, newest first.
        val packs = stickers.orEmpty().mapNotNull { it.sticker.pack }.distinct()
        val sections = packs.map { pack -> pack to stickers.orEmpty().filter { it.sticker.pack == pack } } +
            listOf(null to stickers.orEmpty().filter { it.sticker.pack == null })
        LazyVerticalGrid(
            columns = GridCells.Adaptive(TILE_MIN),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            sections.filter { it.second.isNotEmpty() }.forEach { (pack, list) ->
                if (packs.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            pack ?: stringResource(R.string.sticker_more),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(list, key = { it.sticker.id }) { sticker ->
                    var menu by remember { mutableStateOf(false) }
                    Box(
                        Modifier.aspectRatio(1f).combinedClickable(onClick = { menu = true }, onLongClick = {
                            menu =
                                true
                        }),
                    ) {
                        Checkerboard(Modifier.fillMaxSize())
                        val bitmap by produceState<Bitmap?>(null, sticker.file) {
                            value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(sticker.file.path) }
                        }
                        bitmap?.let { StickerImage(it, Modifier.fillMaxSize().padding(6.dp)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.sticker_share)) }, onClick = {
                                menu = false
                                onShare(sticker)
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.sticker_copy)) }, onClick = {
                                menu = false
                                onCopy(sticker)
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.sticker_delete)) }, onClick = {
                                menu = false
                                onDelete(sticker)
                            })
                        }
                    }
                }
            }
        }
    }
}

private val TILE_MIN = 96.dp
