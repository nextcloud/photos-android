/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.viewer.film

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.library.LibraryRepository
import com.nextcloud.photos.core.data.media.DeviceExport
import com.nextcloud.photos.core.data.media.MediaProbes
import com.nextcloud.photos.core.data.media.Originals
import com.nextcloud.photos.core.data.upload.UploadQueue
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.model.MediaKind
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID
import javax.inject.Inject

/** Where a film's video export is. */
sealed interface FilmExportState {
    data object Idle : FilmExportState

    /** Rendering; [progress] 0…1. */
    data class Running(val progress: Float) : FilmExportState

    /**
     * Done: the video can be shared or saved; [saved] once it is in the device's Movies, [uploadingTo] the folder of
     * the user's Nextcloud it is being uploaded to (Save to Nextcloud).
     */
    data class Done(val file: File, val saved: Boolean = false, val uploadingTo: String? = null) : FilmExportState

    data object Failed : FilmExportState
}

/**
 * "Export video…" of a memory film (SPEC §8, as iOS §15.1 MF-2): renders it ([FilmExporter]) into a folder of its own
 * in the cache, then offers Share… and Save to device. The folder is removed when the export closes, fails or is
 * cancelled; leftovers older than an hour are removed at the next export.
 */
@HiltViewModel
class FilmExportViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val device: DeviceExport,
    private val accounts: AccountRepository,
    private val uploads: UploadQueue,
    private val originals: Originals,
    private val library: LibraryRepository,
    private val probes: MediaProbes,
) : ViewModel() {
    private val mutableState = MutableStateFlow<FilmExportState>(FilmExportState.Idle)
    val state: StateFlow<FilmExportState> = mutableState.asStateFlow()
    private var job: Job? = null
    private var folder: File? = null

    fun start(film: FilmUiState, pictures: FilmPictures, texts: FilmTexts) {
        val plan = film.plan ?: return
        launch(fileName(texts.title)) { target, output, onProgress ->
            val account = accounts.currentAccount.first()
            // The clips' own frames and sound come from their originals (as iOS).
            val clips = FilmClips { item -> account?.let { clipFile(it, item, target) } }
            FilmExporter(context, pictures, clips).export(plan, film.items, texts, film.music, output, onProgress)
        }
    }

    /**
     * "Export video" of a person's "Through the years" film (as iOS FS-1): the faces lined up again for the landscape
     * frame, the words of [texts] drawn in, the calm music; named "Anna – Through the years.mp4".
     */
    fun startYears(film: YearsUiState, pictures: FilmPictures, texts: YearsExportTexts, title: String) {
        val plan = film.plan ?: return
        launch(fileName("${film.person} – $title")) { _, output, onProgress ->
            YearsExporter(context, pictures).export(film.frames, plan, texts, film.music, output, onProgress)
        }
    }

    /** Renders into [name] in a folder of its own with [render], which reports its progress 0…1. */
    private fun launch(name: String, render: suspend (File, File, (Float) -> Unit) -> Unit) {
        job?.cancel()
        mutableState.value = FilmExportState.Running(0f)
        job = viewModelScope.launch {
            val root = File(context.cacheDir, FOLDER)
            withContext(Dispatchers.IO) { removeLeftovers(root) }
            val target = File(root, UUID.randomUUID().toString()).also { folder = it }
            val output = File(target, name)
            try {
                withContext(Dispatchers.IO) { target.mkdirs() }
                render(target, output) { progress ->
                    if (mutableState.value is FilmExportState.Running) {
                        mutableState.value = FilmExportState.Running(progress)
                    }
                }
                mutableState.value = FilmExportState.Done(output)
            } catch (e: CancellationException) {
                clean()
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                // Transformer reports codec and muxer failures as ExportException, pictures as I/O errors.
                PhotosLog.w(TAG, "The film could not be exported", e)
                clean()
                mutableState.value = FilmExportState.Failed
            }
        }
    }

    /**
     * The file a clip's frames come from: a video's original, a Live Photo's motion file, or the video inside an
     * Android motion photo (copied out of the original into [folder]); null when it has none.
     */
    private suspend fun clipFile(account: Account, item: MediaItem, folder: File): File? {
        if (item.kind == MediaKind.VIDEO) return originals.get(account, item)
        val peer = item.livePhotoPeer
        if (peer != null) {
            return library.items(account.id, listOf(peer)).firstOrNull()?.let { originals.get(account, it) }
        }
        val motion = probes.motionVideo(account, item) ?: return null
        val original = originals.get(account, item)
        return withContext(Dispatchers.IO) {
            val out = File(folder, "motion-${item.fileId}.mp4")
            RandomAccessFile(original, "r").use { input ->
                input.seek(motion.offset)
                out.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER)
                    var left = motion.length
                    while (left > 0) {
                        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        left -= read
                    }
                }
            }
            out
        }
    }

    /** The video for the share sheet. */
    fun shareUri(file: File): Uri = FileProvider.getUriForFile(context, context.packageName + PROVIDER_SUFFIX, file)

    /** Copies the video to Movies/Nextcloud Photos. */
    fun save() {
        val done = mutableState.value as? FilmExportState.Done ?: return
        viewModelScope.launch {
            val item = MediaItem(
                fileId = 0, path = "", name = done.file.name, mimeType = MP4, kind = MediaKind.VIDEO,
                size = done.file.length(), etag = "", modifiedTime = 0, uploadTime = null,
                captureTime = System.currentTimeMillis() / MILLIS, width = FilmExporter.WIDTH,
                height = FilmExporter.HEIGHT, latitude = null, longitude = null, place = null, placeCountry = null,
                favorite = false, permissions = null, mountType = null, ownerId = null, hasPreview = false,
                blurHash = null, livePhotoPeer = null, isLivePhotoVideo = false, caption = null,
            )
            val saved = try {
                device.save(item, done.file)
                true
            } catch (e: IOException) {
                PhotosLog.w(TAG, "The film could not be saved", e)
                false
            }
            if (mutableState.value ==
                done
            ) {
                mutableState.value = if (saved) done.copy(saved = true) else FilmExportState.Failed
            }
        }
    }

    /**
     * "Save to Nextcloud" (as iOS): the video goes into the upload queue for the user's upload folder (the one last
     * uploaded to, else the Photos folder); the queue keeps its own copy, so closing the export does not stop it.
     */
    fun saveToNextcloud() {
        val done = mutableState.value as? FilmExportState.Done ?: return
        if (done.uploadingTo != null) return
        viewModelScope.launch {
            val account = accounts.currentAccount.first()
            val folder = account?.let { uploads.destination(it) }
            val added = if (account != null && folder != null) {
                uploads.enqueue(account.id, listOf(shareUri(done.file).toString()), folder, copy = true)
            } else {
                0
            }
            if (mutableState.value == done) {
                mutableState.value = if (added > 0) done.copy(uploadingTo = folder) else FilmExportState.Failed
            }
        }
    }

    /** Cancels a running export, or closes a finished one; its files are removed. */
    fun close() {
        job?.cancel()
        job = null
        clean()
        mutableState.value = FilmExportState.Idle
    }

    override fun onCleared() {
        clean()
    }

    private fun clean() {
        val target = folder ?: return
        folder = null
        target.deleteRecursively()
    }

    private fun removeLeftovers(root: File) {
        val old = System.currentTimeMillis() - LEFTOVER_MS
        root.listFiles()?.filter { it.lastModified() < old }?.forEach { it.deleteRecursively() }
    }

    internal companion object {
        private const val TAG = "FilmExport"
        private const val FOLDER = "films"
        private const val PROVIDER_SUFFIX = ".files"
        private const val MP4 = "video/mp4"
        private const val MILLIS = 1_000L
        private const val LEFTOVER_MS = 3_600_000L
        private const val BUFFER = 64 * 1024
        private const val NAME_LIMIT = 80
        private val UNSAFE = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

        /** The memory's title as a file name ("Lisbon & Porto.mp4"). */
        internal fun fileName(title: String): String =
            (title.replace(UNSAFE, " ").trim().take(NAME_LIMIT).ifBlank { "Memory" }) + ".mp4"
    }
}
