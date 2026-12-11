/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.stickers

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.extras.StickerBook
import com.nextcloud.photos.core.data.people.PeopleRepository
import com.nextcloud.photos.core.domain.extras.CollageRect
import com.nextcloud.photos.core.editing.EditMasks
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.feature.viewer.R
import com.nextcloud.photos.feature.viewer.film.FilmPictures
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.Clock
import javax.inject.Inject

private val STICKER_MIN = 110.dp

/** What happened to a person's sticker pack. */
enum class StickerPackOutcome { MADE, NONE, UNAVAILABLE, FAILED }

data class StickerPackUiState(
    val person: String = "",
    /** The stickers made so far, in the order they were made. */
    val made: List<Bitmap> = emptyList(),
    /** How many photos the pack tries; 0 while they are chosen. */
    val total: Int = 0,
    /** Null while the stickers are made. */
    val outcome: StickerPackOutcome? = null,
)

/**
 * "Make sticker pack" for a person (SPEC §8, as iOS `StickerPackSheet`): up to eight of their photos where the face is
 * large enough ([com.nextcloud.photos.core.domain.extras.StickerSubjects.packPhotos]), each lifted on the device
 * around the person's face and added to the sticker book with an outline, under the person's name.
 */
@HiltViewModel
class StickerPackViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val people: PeopleRepository,
    private val book: StickerBook,
    private val clock: Clock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(StickerPackUiState())
    val state: StateFlow<StickerPackUiState> = mutableState.asStateFlow()

    fun make(person: String, pictures: FilmPictures) {
        if (mutableState.value.person == person) return
        mutableState.value = StickerPackUiState(person)
        val segmenter = EditMasks.segmenter
        if (!segmenter.picksObjects) {
            mutableState.update { it.copy(outcome = StickerPackOutcome.UNAVAILABLE) }
            return
        }
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val photos = try {
                people.stickerPackPhotos(account, person)
            } catch (e: NetworkException) {
                PhotosLog.w(TAG, "Sticker pack photos not read", e)
                mutableState.update { it.copy(outcome = StickerPackOutcome.FAILED) }
                return@launch
            }
            mutableState.update { it.copy(total = photos.size) }
            for ((item, face) in photos) {
                val sticker = lift(item, face, pictures) ?: continue
                val png = withContext(Dispatchers.Default) { png(sticker) }
                book.add(
                    account.id,
                    png,
                    sticker.width,
                    sticker.height,
                    item.fileId,
                    person,
                    StickerStyle.OUTLINE.raw,
                    clock.millis(),
                )
                mutableState.update { it.copy(made = it.made + sticker) }
            }
            mutableState.update {
                it.copy(outcome = if (it.made.isEmpty()) StickerPackOutcome.NONE else StickerPackOutcome.MADE)
            }
        }
    }

    /** The sticker of [item]: the subject that holds the person's [face], with an outline; null when none does. */
    private suspend fun lift(item: MediaItem, face: CollageRect, pictures: FilmPictures): Bitmap? {
        val picture = pictures.load(item, StickerMaker.MAX_SIZE) ?: return null
        return withContext(Dispatchers.Default) {
            StickerMaker.lift(picture, EditMasks.segmenter.objects(picture), face)?.let {
                StickerMaker.styled(it, StickerStyle.OUTLINE)
            }
        }
    }

    private fun png(bitmap: Bitmap): ByteArray = ByteArrayOutputStream().use {
        bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it)
        it.toByteArray()
    }

    private companion object {
        const val TAG = "StickerPack"
        const val PNG_QUALITY = 100
    }
}

/** "Make sticker pack" for [person] with its view model. */
@Composable
fun StickerPackRoute(
    person: String,
    pictures: FilmPictures,
    onClose: () -> Unit,
    viewModel: StickerPackViewModel = hiltViewModel(),
) {
    LaunchedEffect(person) { viewModel.make(person, pictures) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    StickerPackScreen(state, onClose)
}

/** The stickers as they are made, with the progress, then where they went (as iOS `StickerPackSheet`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerPackScreen(state: StickerPackUiState, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.person) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.Close, stringResource(R.string.sticker_close))
                    }
                },
                actions = {
                    if (state.outcome != null) {
                        TextButton(onClick = onClose) { Text(stringResource(R.string.sticker_pack_done)) }
                    }
                },
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(STICKER_MIN),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            item(key = "status", span = { GridItemSpan(maxLineSpan) }) { Status(state) }
            items(state.made.size, key = { it }) { index ->
                Image(
                    state.made[index].asImageBitmap(),
                    contentDescription = stringResource(R.string.sticker_pack_sticker, state.person),
                    modifier = Modifier.aspectRatio(1f),
                )
            }
        }
    }
}

@Composable
private fun Status(state: StickerPackUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.outcome == null) {
            Text(stringResource(R.string.sticker_pack_making, state.person))
            if (state.total > 0) {
                LinearProgressIndicator(
                    progress = { state.made.size.toFloat() / state.total },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    stringResource(R.string.sticker_pack_progress, state.made.size, state.total),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        val message = when (state.outcome) {
            StickerPackOutcome.MADE -> stringResource(R.string.sticker_pack_made)
            StickerPackOutcome.NONE -> stringResource(R.string.sticker_pack_none, state.person)
            StickerPackOutcome.UNAVAILABLE -> stringResource(R.string.sticker_unavailable)
            StickerPackOutcome.FAILED -> stringResource(R.string.sticker_failed)
            null -> null
        }
        message?.let {
            Text(
                it,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
