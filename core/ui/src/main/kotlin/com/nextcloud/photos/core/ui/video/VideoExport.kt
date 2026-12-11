/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.ui.video

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.media.DeviceExport
import com.nextcloud.photos.core.data.upload.UploadQueue
import com.nextcloud.photos.core.logging.PhotosLog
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
import java.util.UUID
import javax.inject.Inject

/** Where a video export is. */
sealed interface VideoExportState {
    data object Idle : VideoExportState

    /** Making the video; [progress] 0…1. */
    data class Running(val progress: Float) : VideoExportState

    /**
     * Done: the video can be shared or saved; [saved] once it is in the device's Movies, [uploadingTo] the folder
     * of the user's Nextcloud it is being uploaded to.
     */
    data class Done(val file: File, val saved: Boolean = false, val uploadingTo: String? = null) : VideoExportState

    data object Failed : VideoExportState
}

/**
 * A video made on the device (the time-lapse of "Then and now", the year in review's cards; as iOS's export sheets):
 * made into a folder of its own in the cache, then Share…, Save to device (Movies/Nextcloud Photos) and Save to
 * Nextcloud (the upload queue, which keeps its own copy). The folder is removed when the export closes, fails or is
 * cancelled; leftovers older than an hour are removed at the next export.
 */
@HiltViewModel
class VideoExportViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val device: DeviceExport,
    private val accounts: AccountRepository,
    private val uploads: UploadQueue,
) : ViewModel() {
    private val mutableState = MutableStateFlow<VideoExportState>(VideoExportState.Idle)
    val state: StateFlow<VideoExportState> = mutableState.asStateFlow()
    private var job: Job? = null
    private var folder: File? = null

    /** Makes the video named [title] ("Lisbon 2014–2025.mp4") with [make], which writes it and reports 0…1. */
    fun start(title: String, make: suspend (output: File, onProgress: (Float) -> Unit) -> Unit) {
        if (mutableState.value is VideoExportState.Running) return
        job?.cancel()
        clean()
        mutableState.value = VideoExportState.Running(0f)
        job = viewModelScope.launch {
            val root = File(context.cacheDir, FOLDER)
            withContext(Dispatchers.IO) { removeLeftovers(root) }
            val target = File(root, UUID.randomUUID().toString()).also { folder = it }
            val output = File(target, fileName(title))
            try {
                withContext(Dispatchers.IO) { target.mkdirs() }
                make(output) { progress ->
                    if (mutableState.value is VideoExportState.Running) {
                        mutableState.value = VideoExportState.Running(progress)
                    }
                }
                mutableState.value = VideoExportState.Done(output)
            } catch (e: CancellationException) {
                clean()
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                // Transformer reports codec and muxer failures as ExportException, pictures as I/O errors.
                PhotosLog.w(TAG, "The video could not be made", e)
                clean()
                mutableState.value = VideoExportState.Failed
            }
        }
    }

    /** The video for the share sheet. */
    fun shareUri(file: File): Uri = FileProvider.getUriForFile(context, context.packageName + PROVIDER_SUFFIX, file)

    /** The system's share sheet for the video. */
    fun shareIntent(file: File, title: String): Intent = Intent.createChooser(
        Intent(Intent.ACTION_SEND)
            .setType(MP4)
            .putExtra(Intent.EXTRA_STREAM, shareUri(file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        title,
    )

    /** Copies the video to Movies/Nextcloud Photos. */
    fun save() {
        val done = mutableState.value as? VideoExportState.Done ?: return
        viewModelScope.launch {
            val saved = try {
                device.save(videoItem(done.file), done.file)
                true
            } catch (e: IOException) {
                PhotosLog.w(TAG, "The video could not be saved", e)
                false
            }
            if (mutableState.value == done) {
                mutableState.value = if (saved) done.copy(saved = true) else VideoExportState.Failed
            }
        }
    }

    /** Uploads the video into the user's upload folder (the one last uploaded to, else the Photos folder). */
    fun saveToNextcloud() {
        val done = mutableState.value as? VideoExportState.Done ?: return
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
                mutableState.value = if (added > 0) done.copy(uploadingTo = folder) else VideoExportState.Failed
            }
        }
    }

    /** Cancels a running export, or closes a finished one; its files are removed. */
    fun close() {
        job?.cancel()
        job = null
        clean()
        mutableState.value = VideoExportState.Idle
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

    private fun videoItem(file: File) = MediaItem(
        fileId = 0, path = "", name = file.name, mimeType = MP4, kind = MediaKind.VIDEO, size = file.length(),
        etag = "", modifiedTime = 0, uploadTime = null, captureTime = System.currentTimeMillis() / MILLIS,
        width = null, height = null, latitude = null, longitude = null, place = null, placeCountry = null,
        favorite = false, permissions = null, mountType = null, ownerId = null, hasPreview = false, blurHash = null,
        livePhotoPeer = null, isLivePhotoVideo = false, caption = null,
    )

    companion object {
        private const val TAG = "VideoExport"

        /** The cache folder the app's file provider shares videos from (the films' too). */
        private const val FOLDER = "films"
        private const val PROVIDER_SUFFIX = ".files"
        private const val MP4 = "video/mp4"
        private const val MILLIS = 1_000L
        private const val LEFTOVER_MS = 3_600_000L
        private const val NAME_LIMIT = 80
        private val UNSAFE = Regex("[\\\\/:*?\"<>|%\\p{Cntrl}]")

        /** A title as a file name (as iOS: unsafe characters out, at most 80 characters, "Video" when empty). */
        fun fileName(title: String): String =
            (title.replace(UNSAFE, "-").trim().take(NAME_LIMIT).ifBlank { "Video" }) + ".mp4"
    }
}
