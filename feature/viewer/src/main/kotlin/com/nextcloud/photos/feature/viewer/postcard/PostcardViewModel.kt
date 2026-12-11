/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.postcard

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.extras.PostcardNames
import com.nextcloud.photos.core.data.extras.PostcardSender
import com.nextcloud.photos.core.data.extras.SentPostcard
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.domain.extras.PostcardContent
import com.nextcloud.photos.core.domain.extras.PostcardLayout
import com.nextcloud.photos.core.domain.extras.PostcardStyle
import com.nextcloud.photos.core.domain.timeline.CaptureTime
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.feature.viewer.R
import com.nextcloud.photos.feature.viewer.film.FilmPictures
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject

/** What the postcard editor does. */
data class PostcardActions(
    val onClose: () -> Unit = {},
    val onStyle: (PostcardStyle) -> Unit = {},
    val onGreeting: (String) -> Unit = {},
    val onMessage: (String) -> Unit = {},
    val onRecipient: (String) -> Unit = {},
    val onTurn: () -> Unit = {},
    val onSend: () -> Unit = {},
    val onCopyLink: () -> Unit = {},
    val onShare: () -> Unit = {},
)

/** The postcard being written (SPEC §8, as iOS §16.7.1). */
data class PostcardUiState(
    val item: MediaItem? = null,
    val photo: Bitmap? = null,
    val content: PostcardContent = PostcardContent(date = LocalDate.ofEpochDay(0)),
    /** The back is shown. */
    val turned: Boolean = false,
    val sending: Boolean = false,
    val sent: SentPostcard? = null,
    val failed: Boolean = false,
    /** The side shown, drawn from the rest (a moment after a change). */
    val preview: Bitmap? = null,
) {
    val layout: PostcardLayout
        get() = PostcardLayout.forPhoto(
            photo?.let { it.width.toDouble() / it.height }
                ?: item?.let { (it.width ?: 1).toDouble() / (it.height ?: 1) }
                ?: 1.5,
        )
}

@HiltViewModel
class PostcardViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val library: LibraryRepository,
    private val sender: PostcardSender,
) : ViewModel() {
    private val mutableState = MutableStateFlow(PostcardUiState())
    val state: StateFlow<PostcardUiState> = mutableState.asStateFlow()
    private var loaded: Long? = null
    private var sides: Pair<File, File>? = null

    init {
        // The side shown is drawn again shortly after the card changed, off the main thread.
        viewModelScope.launch {
            mutableState
                .map { Triple(it.photo, it.content, it.turned) }
                .distinctUntilChanged()
                .debounce(PREVIEW_DELAY_MS)
                .collectLatest { _ ->
                    val current = mutableState.value
                    val side = withContext(Dispatchers.Default) { side(current) }
                    mutableState.update { it.copy(preview = side) }
                }
        }
    }

    /** One side of [state] as it is shown. */
    fun side(state: PostcardUiState): Bitmap = if (state.turned) {
        PostcardRenderer.back(state.photo, state.layout, state.content, texts())
    } else {
        PostcardRenderer.front(state.photo, state.layout, state.content)
    }

    /** The photo (its 4096 px preview), its place as the greeting and postmark, its day. */
    fun load(fileId: Long, pictures: FilmPictures) {
        if (loaded == fileId) return
        loaded = fileId
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val item = library.items(account.id, listOf(fileId)).firstOrNull() ?: return@launch
            val place = item.place.orEmpty()
            val day = CaptureTime.localDate(item.captureTime, null, ZoneId.systemDefault())
            val greeting = if (place.isBlank()) "" else context.getString(R.string.postcard_greeting, place.trim())
            mutableState.update {
                it.copy(item = item, content = it.content.copy(greeting = greeting, place = place, date = day))
            }
            val photo = pictures.load(item, PHOTO_PIXELS)
            mutableState.update { it.copy(photo = photo) }
        }
    }

    fun setStyle(style: PostcardStyle) = edit { it.copy(style = style) }

    fun setGreeting(text: String) = edit { it.copy(greeting = text) }

    fun setMessage(text: String) = edit { it.copy(message = text.take(PostcardContent.MAXIMUM_MESSAGE_LENGTH)) }

    fun setRecipient(text: String) = edit { it.copy(recipient = text) }

    fun turn() = mutableState.update { it.copy(turned = !it.turned) }

    private fun edit(change: (PostcardContent) -> PostcardContent) =
        mutableState.update { if (it.sent != null) it else it.copy(content = change(it.content)) }

    fun texts(): PostcardTexts = PostcardTexts(
        heading = context.getString(R.string.postcard_heading),
        to = context.getString(R.string.postcard_to),
        dateFormat = { it.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) },
    )

    /** Renders both sides, uploads them to `/Postcards/<day> <place>` and makes the public link. */
    fun send() {
        val current = mutableState.value
        if (current.sending || current.sent != null || current.item == null) return
        mutableState.update { it.copy(sending = true, failed = false) }
        viewModelScope.launch {
            try {
                val account = accounts.currentAccount.first() ?: error("No account")
                val (front, back) = render(current)
                val name = current.content.recipient.trim()
                val names = PostcardNames(
                    fallbackFolder = context.getString(R.string.postcard_folder),
                    front = context.getString(R.string.postcard_front_file),
                    back = context.getString(R.string.postcard_back_file),
                    linkLabel = if (name.isEmpty()) {
                        context.getString(R.string.postcard_link_label)
                    } else {
                        context.getString(R.string.postcard_link_label_to, name)
                    },
                )
                val sent = sender.send(account, front.readBytes(), back.readBytes(), current.content, names)
                mutableState.update { it.copy(sending = false, sent = sent, turned = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                PhotosLog.w(TAG, "The postcard could not be sent", e)
                mutableState.update { it.copy(sending = false, failed = true) }
            }
        }
    }

    /** Both sides as JPEGs in the cache, for sending and the share sheet. */
    private suspend fun render(state: PostcardUiState): Pair<File, File> = withContext(Dispatchers.Default) {
        val folder = File(context.cacheDir, FOLDER).apply {
            deleteRecursively()
            mkdirs()
        }
        val front = File(folder, context.getString(R.string.postcard_front_file))
        val back = File(folder, context.getString(R.string.postcard_back_file))
        jpeg(PostcardRenderer.front(state.photo, state.layout, state.content), front)
        jpeg(PostcardRenderer.back(state.photo, state.layout, state.content, texts()), back)
        sides = front to back
        front to back
    }

    private fun jpeg(bitmap: Bitmap, file: File) {
        val bytes = ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            out.toByteArray()
        }
        file.writeBytes(bytes)
        bitmap.recycle()
    }

    /** The two sides for the share sheet. */
    fun shareUris(): List<Uri> = sides?.toList().orEmpty().map {
        FileProvider.getUriForFile(context, context.packageName + PROVIDER_SUFFIX, it)
    }

    private companion object {
        const val TAG = "Postcard"
        const val FOLDER = "postcards"
        const val PROVIDER_SUFFIX = ".files"
        const val PHOTO_PIXELS = 4096
        const val JPEG_QUALITY = 90
        const val PREVIEW_DELAY_MS = 150L
    }
}
