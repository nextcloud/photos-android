/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.editor

import android.content.Context
import com.nextcloud.photos.core.data.accounts.AccountCredentialsProvider
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.editing.EditLibrary
import com.nextcloud.photos.core.data.editing.KeptOriginals
import com.nextcloud.photos.core.data.library.LibrarySync
import com.nextcloud.photos.core.data.library.SyncReason
import com.nextcloud.photos.core.data.media.Originals
import com.nextcloud.photos.core.data.upload.UploadedMedia
import com.nextcloud.photos.core.domain.editing.EditedFiles
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.editing.EditedFile
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaItem
import com.nextcloud.photos.core.network.ClientCredentials
import com.nextcloud.photos.core.network.FileOperations
import com.nextcloud.photos.core.network.NetworkException
import com.nextcloud.photos.core.network.upload.UploadContent
import com.nextcloud.photos.core.network.upload.UploadService
import com.nextcloud.photos.core.network.upload.UploadedFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.UUID
import javax.inject.Inject

/** Why an edit could not be written into a file (as iOS `PhotoEditSaving.Failure`). */
enum class SaveProblem {
    /** The file is shared with the user without permission to change it. */
    READ_ONLY,

    /** The original's format cannot be written back (this app writes JPEG): save a copy instead. */
    UNSUPPORTED_FORMAT,

    /** The file changed on the server meanwhile: nothing was overwritten. */
    CHANGED_ON_SERVER,

    /** The server keeps no (named) versions: the original could not be kept, so the file was not changed. */
    VERSIONS_UNAVAILABLE,

    /** Anything else: offline, a server error, a picture that cannot be read. */
    FAILED,
}

/**
 * Saves an edited photo as a file (SPEC §7.16, as iOS `PhotoEditSaving`, docs/EDIT-FORMAT.md §6): the recipe is
 * rendered on the original at full resolution on the device, and the result either replaces the file — a new version;
 * the original is kept as a named version first, which Nextcloud never expires — or is uploaded as
 * `<name> (edited).jpg` next to it. "Restore Original" puts the kept version back.
 */
class EditedFileSaver @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val credentials: AccountCredentialsProvider,
    private val originals: Originals,
    private val files: FileOperations,
    private val uploads: UploadService,
    private val kept: KeptOriginals,
    private val edits: EditLibrary,
    private val sync: LibrarySync,
    private val albums: AlbumRepository,
) {
    /** Why [item] cannot be replaced by an edited version, or null when it can. */
    fun overwriteProblem(item: MediaItem): SaveProblem? = when {
        !item.isInOwnFiles || !EditedFiles.canWrite(item.permissions) -> SaveProblem.READ_ONLY
        !EditedFiles.canRewrite(item.name) -> SaveProblem.UNSUPPORTED_FORMAT
        else -> null
    }

    /**
     * Replaces the file of [item] with [edits] rendered on it, only the version the app knows (`If-Match`). The
     * original is named first (nothing is replaced when the server cannot), and the photo's recipe is removed
     * afterwards: the edit is part of the file now.
     */
    suspend fun overwrite(account: Account, item: MediaItem, edits: PhotoEdits): SaveProblem? {
        overwriteProblem(item)?.let { return it }
        return attempt(account, "overwrite") { client, dir ->
            val rendered = render(account, item, edits, File(dir, item.name))
            if (!kept.keep(client, item.fileId)) return@attempt SaveProblem.VERSIONS_UNAVAILABLE
            files.replace(client, item.path, rendered, JPEG, ifMatch = item.etag, modifiedAt = item.modifiedTime)
            this.edits.revert(account, item.fileId)
            sync.sync(account, SyncReason.SYNC_NOW)
            null
        }
    }

    /**
     * Uploads [edits] rendered on [item] as `<name> (edited).jpg` in the same folder (another number when taken), and
     * puts it into the user's own albums [item] is in (as iOS).
     */
    suspend fun saveCopy(account: Account, item: MediaItem, edits: PhotoEdits): SaveProblem? =
        attempt(account, "copy") { client, dir ->
            val rendered = render(account, item, edits, File(dir, EditedFiles.copyName(item.name)))
            val folder = item.path.substringBeforeLast('/', "")
            for (attempt in 1..MAX_NAME_ATTEMPTS) {
                val path = "$folder/${EditedFiles.copyName(item.name, attempt)}"
                try {
                    val uploaded = uploads.put(client, path, rendered.content(), item.captureTime, item.captureTime) {}
                    addToAlbums(account, item, path, rendered, uploaded)
                    sync.sync(account, SyncReason.SYNC_NOW)
                    return@attempt null
                } catch (e: NetworkException) {
                    // The name is taken: the next number.
                    if (e.httpStatus != HTTP_PRECONDITION_FAILED) throw e
                }
            }
            SaveProblem.FAILED
        }

    /** The copy goes into the albums of [item]; the copy is saved either way. */
    private suspend fun addToAlbums(
        account: Account,
        item: MediaItem,
        path: String,
        file: File,
        uploaded: UploadedFile,
    ) {
        val fileId = uploaded.fileId
        if (fileId == null) {
            PhotosLog.w(TAG, "Saved copy has no id; not added to albums")
            return
        }
        val copy = UploadedMedia(fileId, path, JPEG, file.length(), item.captureTime, uploaded.etag)
        try {
            albums.addCopy(account.id, item.fileId, copy)
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            PhotosLog.w(TAG, "Adding the saved copy to albums failed", e)
        }
    }

    /** The file of [item] has an original this app (or the iOS app) kept. */
    suspend fun hasKeptOriginal(account: Account, item: MediaItem): Boolean {
        if (!item.isInOwnFiles || !EditedFiles.canWrite(item.permissions)) return false
        return try {
            kept.find(credentials.credentials(account), item.fileId) != null
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            PhotosLog.d(TAG, "Versions not read", e)
            false
        }
    }

    /** The kept original becomes the file again (the edited picture stays a version); the recipe is removed. */
    suspend fun restoreOriginal(account: Account, item: MediaItem): SaveProblem? =
        attempt(account, "restore") { client, _ ->
            if (!kept.restore(client, item.fileId)) return@attempt SaveProblem.VERSIONS_UNAVAILABLE
            this.edits.revert(account, item.fileId)
            sync.sync(account, SyncReason.SYNC_NOW)
            null
        }

    private suspend fun render(account: Account, item: MediaItem, edits: PhotoEdits, target: File): File {
        val original = originals.get(account, item)
        withContext(Dispatchers.Default) { EditedFile.write(original, edits, target) }
        return target
    }

    private suspend fun attempt(
        account: Account,
        what: String,
        block: suspend (ClientCredentials, File) -> SaveProblem?,
    ): SaveProblem? {
        val dir = File(context.cacheDir, "$WORK_DIR/${UUID.randomUUID()}")
        return try {
            withContext(Dispatchers.IO) { dir.mkdirs() }
            block(credentials.credentials(account), dir)
        } catch (e: CancellationException) {
            throw e
        } catch (e: NetworkException) {
            PhotosLog.w(TAG, "Saving ($what) failed", e)
            if (e.httpStatus == HTTP_PRECONDITION_FAILED) SaveProblem.CHANGED_ON_SERVER else SaveProblem.FAILED
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            PhotosLog.w(TAG, "Saving ($what) failed", e)
            SaveProblem.FAILED
        } finally {
            withContext(Dispatchers.IO) { dir.deleteRecursively() }
        }
    }

    private fun File.content() = object : UploadContent {
        override val length: Long = this@content.length()

        override fun open(offset: Long): InputStream = inputStream().also { it.skip(offset) }
    }

    private companion object {
        const val TAG = "EditedFileSaver"
        const val WORK_DIR = "edited-files"
        const val JPEG = "image/jpeg"
        const val MAX_NAME_ATTEMPTS = 20
        const val HTTP_PRECONDITION_FAILED = 412
    }
}
