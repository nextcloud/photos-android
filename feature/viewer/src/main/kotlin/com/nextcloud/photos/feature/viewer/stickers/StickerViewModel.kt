/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.stickers

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.extras.StickerBook
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.editing.EditMasks
import com.nextcloud.photos.feature.viewer.film.FilmPictures
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Clock
import javax.inject.Inject

/** Where making a sticker is. */
enum class StickerProgress { LIFTING, READY, NO_SUBJECT, UNAVAILABLE, FAILED }

data class StickerUiState(
    val progress: StickerProgress = StickerProgress.LIFTING,
    val style: StickerStyle = StickerStyle.OUTLINE,
    val sticker: Bitmap? = null,
    /** Added to the sticker book (in this style). */
    val added: Boolean = false,
)

/** What the sticker sheet does. */
data class StickerActions(
    val onClose: () -> Unit = {},
    val onStyle: (StickerStyle) -> Unit = {},
    val onShare: () -> Unit = {},
    val onCopy: () -> Unit = {},
    val onAdd: () -> Unit = {},
)

/** Make Sticker (SPEC §8, as iOS §15.8.2): lifts the photo's subjects with the device's segmentation. */
@HiltViewModel
class StickerViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val library: LibraryRepository,
    private val book: StickerBook,
    private val clock: Clock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(StickerUiState())
    val state: StateFlow<StickerUiState> = mutableState.asStateFlow()
    private var cutout: Bitmap? = null
    private var source: Long? = null

    fun load(fileId: Long, pictures: FilmPictures) {
        if (source == fileId) return
        source = fileId
        val segmenter = EditMasks.segmenter
        if (!segmenter.picksObjects) {
            mutableState.update { it.copy(progress = StickerProgress.UNAVAILABLE) }
            return
        }
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val item = library.items(account.id, listOf(fileId)).firstOrNull()
            val picture = item?.let { pictures.load(it, StickerMaker.MAX_SIZE) }
            if (picture == null) {
                mutableState.update { it.copy(progress = StickerProgress.FAILED) }
                return@launch
            }
            val lifted = withContext(Dispatchers.Default) {
                StickerMaker.lift(picture, segmenter.objects(picture))
            }
            cutout = lifted
            if (lifted == null) {
                mutableState.update { it.copy(progress = StickerProgress.NO_SUBJECT) }
            } else {
                restyle(mutableState.value.style)
            }
        }
    }

    fun setStyle(style: StickerStyle) {
        mutableState.update { it.copy(style = style, added = false) }
        restyle(style)
    }

    private fun restyle(style: StickerStyle) {
        val cut = cutout ?: return
        viewModelScope.launch {
            val sticker = withContext(Dispatchers.Default) { StickerMaker.styled(cut, style) }
            mutableState.update {
                if (it.style == style) it.copy(sticker = sticker, progress = StickerProgress.READY) else it
            }
        }
    }

    /** The sticker as a transparent PNG for the share sheet or the clipboard. */
    suspend fun pngUri(): Uri? {
        val sticker = mutableState.value.sticker ?: return null
        val file = withContext(Dispatchers.IO) {
            val folder = File(context.cacheDir, FOLDER).apply {
                deleteRecursively()
                mkdirs()
            }
            File(folder, "Sticker.png").also { it.writeBytes(png(sticker)) }
        }
        return FileProvider.getUriForFile(context, context.packageName + PROVIDER_SUFFIX, file)
    }

    fun addToBook() {
        val current = mutableState.value
        val sticker = current.sticker ?: return
        if (current.added) return
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val bytes = withContext(Dispatchers.Default) { png(sticker) }
            book.add(account.id, bytes, sticker.width, sticker.height, source, null, current.style.raw, clock.millis())
            mutableState.update { it.copy(added = true) }
        }
    }

    private fun png(bitmap: Bitmap): ByteArray = ByteArrayOutputStream().use {
        bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it)
        it.toByteArray()
    }

    private companion object {
        const val FOLDER = "stickers"
        const val PROVIDER_SUFFIX = ".files"
        const val PNG_QUALITY = 100
    }
}
