/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.cleanup

import com.nextcloud.photos.core.data.library.LibraryDatabases
import com.nextcloud.photos.core.database.library.SimilarityEntity
import com.nextcloud.photos.core.database.library.SimilarityRow
import com.nextcloud.photos.core.domain.cleanup.BestShot
import com.nextcloud.photos.core.domain.cleanup.GreyPicture
import com.nextcloud.photos.core.domain.cleanup.PerceptualHash
import com.nextcloud.photos.core.domain.cleanup.ShotHash
import com.nextcloud.photos.core.domain.cleanup.SimilarShots
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.core.model.MediaPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The previews "Similar shots" measures (SPEC §7.15): the image loader's cached previews (the grid's, the viewer's)
 * decoded in grey. Only reads from the server's preview endpoint, as the grid does; no image data leaves the device.
 */
interface SimilarityPreviews {
    /**
     * The photo's preview in grey, its long edge at most [longEdge] pixels, from the preview bucket that fits
     * [longEdge] (256 px for hashes, 1024 px for the best shot); when [fetch], a preview not cached yet is loaded
     * first. Null when there is none.
     */
    suspend fun grey(account: Account, fileId: Long, etag: String, longEdge: Int, fetch: Boolean): GreyPicture?
}

/** How far a run got, for the progress on the Clean up screen. */
data class SimilarProgress(val done: Int, val total: Int)

/**
 * Compares the photos of an account for "Similar shots" on this device (SPEC §7.15, as iOS `SimilarityIndexer` and
 * `BestShotAnalyzer`), incrementally: each photo version is hashed once (dHash and pHash of its small preview,
 * [PerceptualHash]); then the shots of the series found are analysed for the best shot (sharpness and exposure of the
 * 1024 px preview at 768 px, [BestShot]). Everything is kept in the account's library index; nothing is uploaded.
 */
@Singleton
class SimilarIndexer @Inject constructor(
    private val databases: LibraryDatabases,
    private val previews: SimilarityPreviews,
) {
    /**
     * Hashes what is missing, then analyses the series for their best shots, until done or [shouldContinue] says stop.
     * With [fetch] previews that are not cached are loaded (on unmetered networks); else only cached ones count.
     * Returns the number of photos measured.
     */
    suspend fun run(
        account: Account,
        fetch: Boolean,
        shouldContinue: () -> Boolean = { true },
        progress: suspend (SimilarProgress) -> Unit = {},
    ): Int = withContext(Dispatchers.Default) {
        val dao = databases.get(account.id).similarityDao()
        val todo = dao.unhashed()
        var done = 0
        val pending = mutableListOf<SimilarityEntity>()
        for (photo in todo) {
            if (!shouldContinue()) break
            val picture = load(account, photo.fileId, photo.etag, HASH_EDGE, fetch)
            if (picture != null) {
                val hash = PerceptualHash.of(picture)
                pending += SimilarityEntity(photo.fileId, photo.etag, hash.difference, hash.perceptual)
            }
            done++
            if (pending.size >= BATCH) {
                dao.store(pending.toList())
                pending.clear()
                progress(SimilarProgress(done, todo.size))
            }
        }
        if (pending.isNotEmpty()) dao.store(pending)
        progress(SimilarProgress(done, todo.size))
        if (shouldContinue()) done += analyseBestShots(account, fetch, shouldContinue, progress)
        done
    }

    /** Analyses the shots of the series found that are not analysed yet (one file per shot: the one shown). */
    private suspend fun analyseBestShots(
        account: Account,
        fetch: Boolean,
        shouldContinue: () -> Boolean,
        progress: suspend (SimilarProgress) -> Unit,
    ): Int {
        val dao = databases.get(account.id).similarityDao()
        val rows = dao.hashed()
        val byId = rows.associateBy { it.fileId }
        val todo = SimilarShots.groups(rows.map { it.toPhoto() })
            .flatMap { group -> group.shots.map { shot -> shot.first() } }
            .mapNotNull { byId[it] }
            .filter { !it.signalsTried }
        var done = 0
        for (row in todo) {
            if (!shouldContinue()) break
            val picture = load(account, row.fileId, row.etag, BestShot.ANALYSIS_EDGE, fetch)
            // Not cached (or not loaded now): tried again in a later run.
            if (picture != null) dao.setSignals(row.fileId, row.etag, encode(analyse(picture)))
            done++
            progress(SimilarProgress(done, todo.size))
        }
        return done
    }

    private suspend fun load(account: Account, fileId: Long, etag: String, edge: Int, fetch: Boolean): GreyPicture? =
        try {
            previews.grey(account, fileId, etag, edge, fetch)
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            // A preview that cannot be loaded or decoded is left out, the rest goes on.
            PhotosLog.w(TAG, "Preview of $fileId not readable", e)
            null
        }

    companion object {
        private const val TAG = "SimilarIndexer"

        /** Long edge of the picture hashed: the grid's preview bucket. */
        const val HASH_EDGE = 256
        private const val BATCH = 32

        /** Sharpness and exposure of a picture (faces need a detector; none yet on Android). */
        fun analyse(picture: GreyPicture): BestShot.Signals {
            val grey = picture.fitted(BestShot.ANALYSIS_EDGE)
            val exposure = grey.exposure()
            return BestShot.Signals(
                sharpness = grey.sharpness(grey.laplacian()),
                exposure = exposure.score,
                highlights = exposure.highlights,
                shadows = exposure.shadows,
            )
        }

        private val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

        /** The signals as JSON in the shape of iOS `BestShot.Signals` (Codable). */
        fun encode(signals: BestShot.Signals): String =
            json.encodeToString(StoredSignals.serializer(), StoredSignals.of(signals))

        /** Null for JSON that is not signals, or signals of an older analysis (analysed again). */
        fun decode(text: String?): BestShot.Signals? = text?.let {
            runCatching { json.decodeFromString(StoredSignals.serializer(), it) }.getOrNull()
                ?.takeIf { stored -> stored.version >= BestShot.CURRENT_VERSION }
                ?.toSignals()
        }
    }
}

/** A hashed row of the index as the grouping needs it. */
internal fun SimilarityRow.toPhoto() = SimilarShots.Photo(
    id = fileId,
    date = captureTime,
    hash = ShotHash(dhash, phash),
    isFavorite = favorite,
    size = size,
    name = name,
    directory = path.substringBeforeLast('/', ""),
    canDelete = MediaPaths.isInOwnFiles(path) && permissions?.contains(DELETE_PERMISSION) != false,
    signals = SimilarIndexer.decode(signals),
)

private const val DELETE_PERMISSION = 'D'

@Serializable
private data class StoredFace(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val eyesOpen: Float? = null,
    val isSmiling: Boolean? = null,
    val yaw: Float? = null,
    val pitch: Float? = null,
    val quality: Float? = null,
)

@Serializable
private data class StoredSignals(
    val version: Int,
    val sharpness: Float,
    val subjectSharpness: Float? = null,
    val exposure: Float,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val faces: List<StoredFace> = emptyList(),
    val aesthetics: Float? = null,
    val isUtility: Boolean = false,
) {
    fun toSignals() = BestShot.Signals(
        version = version,
        sharpness = sharpness,
        subjectSharpness = subjectSharpness,
        exposure = exposure,
        highlights = highlights,
        shadows = shadows,
        faces = faces.map {
            BestShot.Face(it.x, it.y, it.width, it.height, it.eyesOpen, it.isSmiling, it.yaw, it.pitch, it.quality)
        },
        aesthetics = aesthetics,
        isUtility = isUtility,
    )

    companion object {
        fun of(s: BestShot.Signals) = StoredSignals(
            version = s.version,
            sharpness = s.sharpness,
            subjectSharpness = s.subjectSharpness,
            exposure = s.exposure,
            highlights = s.highlights,
            shadows = s.shadows,
            faces = s.faces.map {
                StoredFace(it.x, it.y, it.width, it.height, it.eyesOpen, it.isSmiling, it.yaw, it.pitch, it.quality)
            },
            aesthetics = s.aesthetics,
            isUtility = s.isUtility,
        )
    }
}
