/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.labels

import android.graphics.Bitmap
import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.database.library.ContentLabelEntity
import com.nextcloud.photos.core.domain.search.ContentLabels
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** What the recognizer found in a picture, before [ContentLabels] picks what is kept. */
data class Recognition(val labels: List<ContentLabels.Label>, val lines: List<String>)

/**
 * The on-device recognition of what photos show and the text in them (SR-7, SPEC §7.20): ML Kit's image labelling
 * and text recognition in Google Play builds; none in F-Droid builds ([isAvailable] false), where Settings does not
 * offer it and search works without it.
 */
interface ContentRecognizer {
    val isAvailable: Boolean

    /** Labels and lines of text in [picture]; throws when the recognizer cannot run right now. */
    suspend fun recognize(picture: Bitmap): Recognition
}

/**
 * The cached previews the recognition looks at: only what the grid and the viewer already loaded, nothing is
 * downloaded for it (as iOS `ContentLabeler`).
 */
interface LabelPreviews {
    /** The largest cached preview of this version of the photo, decoded to at most 1024 px; null when none is. */
    suspend fun cached(account: Account, fileId: Long, etag: String): Bitmap?
}

/**
 * Recognises what the photos of an account show ("dog", "beach") and the text in them, so that search finds them
 * without the server (SR-7, as iOS `ContentLabeler`): the cached preview of each photo version once, newest photos
 * first, in batches that are kept as they are done, so a run that is stopped goes on where it was the next time.
 * Photos without a cached preview are left for a later run. The results stay in the account's library index on this
 * device and are never uploaded.
 */
@Singleton
class ContentLabeler @Inject constructor(
    private val databases: LibraryDatabases,
    private val previews: LabelPreviews,
    private val recognizer: ContentRecognizer,
) {
    /** Looks at what is missing until done or [shouldContinue] says stop. Returns how many photos were looked at. */
    suspend fun run(account: Account, shouldContinue: () -> Boolean = { true }): Int =
        withContext(Dispatchers.Default) {
            if (!recognizer.isAvailable) return@withContext 0
            val dao = databases.get(account.id).contentLabelDao()
            val todo = dao.todo()
            var labeled = 0
            var failures = 0
            val pending = mutableListOf<ContentLabelEntity>()
            val photos = todo.iterator()
            while (photos.hasNext() && shouldContinue() && failures < MAX_FAILURES) {
                val photo = photos.next()
                // Not cached: left for a later run, after the photo has been on screen.
                val picture = load(account, photo.fileId, photo.etag)
                val recognition = picture?.let { recognize(it, photo.fileId) }
                // Not stored: tried again by a later run. Repeated failures end this one (the recognizer is not
                // available right now).
                if (picture != null && recognition == null) failures++
                if (recognition != null) {
                    pending += ContentLabelEntity(
                        fileId = photo.fileId,
                        etag = photo.etag,
                        labels = ContentLabels.words(recognition.labels).joinToString(" "),
                        text = ContentLabels.text(recognition.lines),
                        labeledAt = System.currentTimeMillis(),
                    )
                }
                if (pending.size >= BATCH) {
                    dao.store(pending.toList())
                    labeled += pending.size
                    pending.clear()
                }
            }
            if (pending.isNotEmpty()) {
                dao.store(pending)
                labeled += pending.size
            }
            if (labeled > 0) PhotosLog.i(TAG, "Recognised $labeled photos on this device")
            labeled
        }

    /** What [picture] shows (recycled afterwards); null when the recognizer failed. */
    private suspend fun recognize(picture: Bitmap, fileId: Long): Recognition? = try {
        recognizer.recognize(picture)
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        PhotosLog.w(TAG, "Recognising $fileId failed", e)
        null
    } finally {
        picture.recycle()
    }

    private suspend fun load(account: Account, fileId: Long, etag: String): Bitmap? = try {
        previews.cached(account, fileId, etag)
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        // A preview that cannot be read is left out, the rest goes on.
        PhotosLog.w(TAG, "Preview of $fileId not readable", e)
        null
    }

    private companion object {
        const val TAG = "ContentLabeler"
        const val BATCH = 16
        const val MAX_FAILURES = 3
    }
}
