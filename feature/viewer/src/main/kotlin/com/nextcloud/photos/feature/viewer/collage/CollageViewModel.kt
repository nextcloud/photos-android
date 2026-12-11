/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.collage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.memories.MemoriesRepository
import com.nextcloud.photos.core.data.upload.UploadQueue
import com.nextcloud.photos.core.domain.extras.CollageLayout
import com.nextcloud.photos.core.domain.extras.CollageLayouts
import com.nextcloud.photos.core.domain.extras.CollagePhoto
import com.nextcloud.photos.core.domain.extras.CollagePicker
import com.nextcloud.photos.core.domain.extras.CollageRect
import com.nextcloud.photos.core.domain.extras.CollageStyle
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import com.nextcloud.photos.core.ui.CollageSource
import com.nextcloud.photos.core.ui.memories.MemoryText
import com.nextcloud.photos.feature.viewer.film.FilmFocus
import com.nextcloud.photos.feature.viewer.film.FilmPictures
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlin.random.Random

/** What the collage editor shows (SPEC §8, as iOS §15.8.3 `CollageModel`). */
data class CollageUiState(
    val loading: Boolean = true,
    val items: List<MediaItem> = emptyList(),
    val style: CollageStyle = CollageStyle.MOSAIC,
    val theme: CollageTheme = CollageTheme.CLASSIC,
    val format: CollageFormat = CollageFormat.SQUARE,
    val title: String = "",
    val subtitle: String = "",
    val seed: ULong = 1u,
    /** The photo picked to be swapped with the next one tapped. */
    val swapping: Long? = null,
    val pictures: Map<Long, CollagePicture> = emptyMap(),
    val working: Boolean = false,
    val message: CollageMessage? = null,
) {
    val hasTitle: Boolean get() = title.isNotBlank() || subtitle.isNotEmpty()

    val ids: List<Long> get() = items.map { it.fileId }

    val layout: CollageLayout
        get() = CollageLayouts.layout(
            style,
            items.map { item ->
                val picture = pictures[item.fileId]
                val aspect = picture?.let { it.bitmap.width.toDouble() / it.bitmap.height.coerceAtLeast(1) }
                    ?: item.aspect()
                CollagePhoto(item.fileId, aspect, picture?.focus ?: CollageRect.UNIT)
            },
            format.canvasWidth,
            format.canvasHeight,
            hasTitle,
            seed,
        )

    private fun MediaItem.aspect(): Double {
        val w = width ?: return 1.0
        val h = height ?: return 1.0
        return if (w > 0 && h > 0) w.toDouble() / h else 1.0
    }
}

/** The editor's actions. */
data class CollageActions(
    val onClose: () -> Unit = {},
    val onStyle: (CollageStyle) -> Unit = {},
    val onTheme: (CollageTheme) -> Unit = {},
    val onFormat: (CollageFormat) -> Unit = {},
    val onTitle: (String) -> Unit = {},
    val onTap: (Long) -> Unit = {},
    val onShuffle: () -> Unit = {},
    val onRemove: () -> Unit = {},
    val onShare: (pdf: Boolean) -> Unit = {},
    val onSave: () -> Unit = {},
)

/** What happened after an export or a save. */
sealed interface CollageMessage {
    /** Saved into [folder] of the user's Nextcloud (uploading in the background). */
    data class Saved(val folder: String) : CollageMessage

    data object Failed : CollageMessage

    /** Ready for the share sheet. */
    data class Share(val uri: Uri, val mimeType: String) : CollageMessage
}

@HiltViewModel
@Suppress("TooManyFunctions") // one action per control of the editor
class CollageViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val library: LibraryRepository,
    private val albums: AlbumRepository,
    private val memories: MemoriesRepository,
    private val uploads: UploadQueue,
) : ViewModel() {
    private val mutableState = MutableStateFlow(CollageUiState())
    val state: StateFlow<CollageUiState> = mutableState.asStateFlow()
    private var loaded: CollageSource? = null
    private var pictures: FilmPictures = FilmPictures.None

    /** Reads the photos of [source] once and loads their pictures (1024 px for the screen) with [loader]. */
    fun load(source: CollageSource, loader: FilmPictures) {
        if (source == loaded) return
        loaded = source
        pictures = loader
        viewModelScope.launch {
            val account = accounts.currentAccount.first() ?: return@launch
            val request = when (source) {
                is CollageSource.Selection -> {
                    val byId = library.items(account.id, source.fileIds).associateBy { it.fileId }
                    val photos = source.fileIds.mapNotNull { byId[it] }
                        .filter { it.kind == MediaKind.IMAGE }
                        .take(CollageStyle.GRID.maxPhotos)
                    Triple(photos, "", "")
                }

                is CollageSource.Album -> {
                    val album = albums.album(account.id, source.albumId).first()
                    val entries = library.albumTimeline(account.id, source.albumId).first()
                    val items = library.items(account.id, entries.map { it.fileId })
                    Triple(CollagePicker.pick(items), album?.name.orEmpty(), "")
                }

                is CollageSource.Memory -> {
                    val memory = memories.memory(account.id, source.memoryId).first()
                    val items = memory?.let { library.items(account.id, it.items) }.orEmpty()
                    val locale = Locale.getDefault()
                    val title = memory?.let { MemoryText.title(context.resources, it, locale) }.orEmpty()
                    val dates = memory?.let { MemoryText.dateLine(context.resources, it, locale) }.orEmpty()
                    Triple(CollagePicker.pick(items), title, dates)
                }
            }
            val (items, title, subtitle) = request
            // A memory's card with a big first photo and its title; a selection as a mosaic.
            val style = if (title.isNotEmpty()) CollageStyle.MAGAZINE else CollageStyle.MOSAIC
            mutableState.update {
                it.copy(loading = false, items = items, title = title, subtitle = subtitle, style = style)
            }
            loadPictures(items, SCREEN_PIXELS)
        }
    }

    /** Loads the pictures at [pixels] and finds the faces each must keep in view (once per photo). */
    private suspend fun loadPictures(items: List<MediaItem>, pixels: Int) {
        val limit = Semaphore(PARALLEL_LOADS)
        coroutineScopeLoad(items) { item ->
            limit.withPermit {
                val bitmap = pictures.load(item, pixels) ?: return@withPermit null
                val known = mutableState.value.pictures[item.fileId]?.focus
                val focus = known ?: withContext(Dispatchers.Default) {
                    FilmFocus.faces(bitmap)?.let { CollageRect(it.x, it.y, it.width, it.height) }
                }
                item.fileId to CollagePicture(bitmap, focus)
            }
        }.filterNotNull().let { loaded ->
            mutableState.update { it.copy(pictures = it.pictures + loaded) }
        }
    }

    private suspend fun <T> coroutineScopeLoad(items: List<MediaItem>, block: suspend (MediaItem) -> T): List<T> =
        kotlinx.coroutines.coroutineScope { items.map { async { block(it) } }.awaitAll() }

    fun setStyle(style: CollageStyle) = mutableState.update { it.copy(style = style) }

    fun setTheme(theme: CollageTheme) = mutableState.update { it.copy(theme = theme) }

    fun setFormat(format: CollageFormat) = mutableState.update { it.copy(format = format) }

    fun setTitle(title: String) = mutableState.update { it.copy(title = title) }

    /** Taps on photos: the first picks one, the second swaps the two, the same one again lets go. */
    fun tap(fileId: Long) = mutableState.update { state ->
        val first = state.swapping
        when {
            first == null -> state.copy(swapping = fileId)

            first == fileId -> state.copy(swapping = null)

            else -> {
                val order = CollagePicker.swapped(state.ids, first, fileId)
                val byId = state.items.associateBy { it.fileId }
                state.copy(items = order.mapNotNull { byId[it] }, swapping = null)
            }
        }
    }

    /** Leaves the picked photo out (one always stays). */
    fun removePicked() = mutableState.update { state ->
        val picked = state.swapping ?: return@update state
        if (state.items.size <= 1) return@update state
        state.copy(items = state.items.filterNot { it.fileId == picked }, swapping = null)
    }

    /** A new order (another photo first) and a new turn of the prints. */
    fun shuffle() = mutableState.update { state ->
        if (state.items.size <= 1) return@update state
        val first = state.items.first().fileId
        var shuffled = state.items.shuffled()
        while (state.items.size > 2 && shuffled.first().fileId == first) shuffled = state.items.shuffled()
        state.copy(items = shuffled, seed = Random.nextLong(1, Long.MAX_VALUE).toULong(), swapping = null)
    }

    fun messageShown() = mutableState.update { it.copy(message = null) }

    /** Renders the collage as a JPEG (3000 px on the long edge) or a print-size PDF for the share sheet. */
    fun share(pdf: Boolean) = work {
        val file = if (pdf) renderPdf() else renderJpeg()
        val uri = FileProvider.getUriForFile(context, context.packageName + PROVIDER_SUFFIX, file)
        CollageMessage.Share(uri, if (pdf) PDF else JPEG)
    }

    /** Uploads the JPEG as "Collage <date time>.jpg" into the upload folder (as iOS); the upload syncs the library. */
    fun saveToNextcloud() = work {
        val account = accounts.currentAccount.first() ?: return@work CollageMessage.Failed
        val file = renderJpeg()
        val uri = FileProvider.getUriForFile(context, context.packageName + PROVIDER_SUFFIX, file)
        val folder = uploads.destination(account)
        val added = uploads.enqueue(account.id, listOf(uri.toString()), folder, copy = true)
        if (added > 0) CollageMessage.Saved(folder) else CollageMessage.Failed
    }

    private fun work(block: suspend () -> CollageMessage) {
        if (mutableState.value.working) return
        mutableState.update { it.copy(working = true) }
        viewModelScope.launch {
            val message = try {
                // The 4096 px previews for an export, as iOS.
                loadPictures(mutableState.value.items, EXPORT_PIXELS)
                block()
            } catch (e: IOException) {
                PhotosLog.w(TAG, "The collage could not be made", e)
                CollageMessage.Failed
            }
            mutableState.update { it.copy(working = false, message = message) }
        }
    }

    private suspend fun renderJpeg(): File = withContext(Dispatchers.Default) {
        val state = mutableState.value
        val layout = state.layout
        val scale = EXPORT_SIDE / CollageFormat.LOGICAL_SIDE
        val bitmap = Bitmap.createBitmap(
            (layout.canvasWidth * scale).roundToInt(),
            (layout.canvasHeight * scale).roundToInt(),
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        canvas.scale(scale.toFloat(), scale.toFloat())
        CollageRenderer.draw(canvas, layout, state.ids, state.pictures, state.theme, state.title, state.subtitle)
        val file = output(fileName())
        withContext(Dispatchers.IO) {
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
        }
        bitmap.recycle()
        file
    }

    private suspend fun renderPdf(): File = withContext(Dispatchers.Default) {
        val state = mutableState.value
        val layout = state.layout
        val format = state.format
        val document = PdfDocument()
        val page = document.startPage(PdfDocument.PageInfo.Builder(format.printWidth, format.printHeight, 1).create())
        val scale = (format.printWidth / layout.canvasWidth).toFloat()
        page.canvas.scale(scale, scale)
        CollageRenderer.draw(page.canvas, layout, state.ids, state.pictures, state.theme, state.title, state.subtitle)
        document.finishPage(page)
        val file = output(fileName().removeSuffix(".jpg") + ".pdf")
        withContext(Dispatchers.IO) { file.outputStream().use { document.writeTo(it) } }
        document.close()
        file
    }

    private suspend fun output(name: String): File = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, FOLDER)
        folder.listFiles()?.forEach { it.delete() }
        folder.mkdirs()
        File(folder, name)
    }

    companion object {
        private const val TAG = "Collage"
        private const val FOLDER = "collages"
        private const val PROVIDER_SUFFIX = ".files"
        private const val SCREEN_PIXELS = 1024
        private const val EXPORT_PIXELS = 4096
        private const val EXPORT_SIDE = 3000.0
        private const val JPEG_QUALITY = 90
        private const val PARALLEL_LOADS = 4
        const val JPEG = "image/jpeg"
        const val PDF = "application/pdf"

        /** "Collage 2026-11-24 15.04.12.jpg" (as iOS). */
        fun fileName(now: LocalDateTime = LocalDateTime.now()): String =
            "Collage ${now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss", Locale.ROOT))}.jpg"
    }
}
