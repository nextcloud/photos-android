/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.tv.channel

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.core.content.edit
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.nextcloud.android.common.ui.image.model.NextcloudPreviewRequest
import com.nextcloud.android.common.ui.image.model.PreviewSize
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.logging.PhotosLog
import com.nextcloud.photos.core.model.Account
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Something stopped part-way that the home screen's Watch Next row offers to continue. */
data class TvContinue(
    /** One card per memory, album or video: a newer stop replaces the card. */
    val key: String,
    val link: TvLink,
    val title: String,
    val description: String?,
    /** The photo or video shown last, the card's picture. */
    val fileId: Long,
    val etag: String,
    val positionMillis: Long,
    val durationMillis: Long,
)

/**
 * When a stop is worth a Watch Next card (SPEC §9, the Android TV counterpart of "Up Next"; iOS has none): a
 * slideshow stopped after its first photo and before its last, a video after [MIN_VIDEO_MILLIS] and before
 * [FINISHED_SHARE] of it. A slideshow that reached its last photo or a video watched to the end is finished: its card
 * goes.
 */
object TvWatchNextPlan {
    const val MIN_VIDEO_MILLIS = 10_000L
    const val FINISHED_SHARE = 0.95

    sealed interface Decision {
        data object Continue : Decision

        data object Finished : Decision

        /** Too little was seen to offer it: the card, if any, stays as it was. */
        data object Ignore : Decision
    }

    /** A slideshow of [count] photos stopped at [step] (photos in order from 0, round and round). */
    fun slideshow(step: Long, count: Int): Decision = when {
        count < 2 || step >= count - 1 -> Decision.Finished
        step < 1 -> Decision.Ignore
        else -> Decision.Continue
    }

    fun video(positionMillis: Long, durationMillis: Long): Decision = when {
        durationMillis <= 0 -> Decision.Ignore
        positionMillis >= durationMillis * FINISHED_SHARE -> Decision.Finished
        positionMillis < MIN_VIDEO_MILLIS -> Decision.Ignore
        else -> Decision.Continue
    }

    /** A card's picture: in the channel's folder, so [TvChannelArtProvider] serves it; never removed by the channel. */
    fun posterName(fileId: Long, etag: String): String =
        "$POSTER_PREFIX$fileId-${etag.filter { it.isLetterOrDigit() }.take(MAX_ETAG)}.jpg"

    const val POSTER_PREFIX = "wn-"
    private const val MAX_ETAG = 32
}

/**
 * The TV app's cards in the home screen's Watch Next row (`androidx.tvprovider` `WatchNextProgram`,
 * `WATCH_NEXT_TYPE_CONTINUE`): memory and album slideshows and videos stopped part-way, with their progress, opening
 * where they stopped. All of them go when another account is shown or the account is logged out (their links name
 * the account's photos).
 */
@Singleton
class TvWatchNext @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val imageLoader: dagger.Lazy<ImageLoader>,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val folder = File(context.filesDir, FOLDER)
    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

    /** Forgets the cards when the account shown changes or the last one is logged out. */
    fun start(scope: CoroutineScope) {
        if (!supported) return
        scope.launch {
            accounts.currentAccount.map { it?.id?.value }.distinctUntilChanged().collect { id ->
                if (id != prefs.getString(ACCOUNT, null)) {
                    runCatching { clear() }.onFailure { PhotosLog.w(TAG, "Watch Next not cleared", it) }
                    prefs.edit { putString(ACCOUNT, id) }
                }
            }
        }
    }

    /**
     * A slideshow of [count] photos stopped at [step]: a card to continue, or its card goes when it finished. Runs
     * on after the screen closed.
     */
    fun slideshowStopped(item: TvContinue, step: Long, count: Int) =
        decide(item, TvWatchNextPlan.slideshow(step, count))

    fun videoStopped(item: TvContinue) = decide(item, TvWatchNextPlan.video(item.positionMillis, item.durationMillis))

    private fun decide(item: TvContinue, decision: TvWatchNextPlan.Decision) {
        if (!supported || decision == TvWatchNextPlan.Decision.Ignore) return
        scope.launch {
            runCatching {
                val account = accounts.currentAccount.first() ?: return@launch
                when (decision) {
                    TvWatchNextPlan.Decision.Continue -> publish(account, item)
                    TvWatchNextPlan.Decision.Finished -> remove(item.key)
                    TvWatchNextPlan.Decision.Ignore -> Unit
                }
            }.onFailure { PhotosLog.w(TAG, "Watch Next not updated", it) }
        }
    }

    @SuppressLint("RestrictedApi")
    private suspend fun publish(account: Account, item: TvContinue) = lock.withLock {
        withContext(Dispatchers.IO) {
            removeLocked(item.key, keep = TvWatchNextPlan.posterName(item.fileId, item.etag))
            val poster = poster(account, item)
            val builder = WatchNextProgram.Builder()
                .setType(TvContractCompat.WatchNextPrograms.TYPE_CLIP)
                .setWatchNextType(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                .setLastEngagementTimeUtcMillis(System.currentTimeMillis())
                .setTitle(item.title)
                .setDescription(item.description)
                .setLastPlaybackPositionMillis(item.positionMillis.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                .setDurationMillis(item.durationMillis.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                .setIntentUri(Uri.parse(item.link.uri))
                .setInternalProviderId(item.key)
            if (poster != null) {
                builder.setPosterArtUri(poster)
                    .setPosterArtAspectRatio(TvContractCompat.WatchNextPrograms.ASPECT_RATIO_16_9)
            }
            val id = PreviewChannelHelper(context).publishWatchNextProgram(builder.build())
            if (id >= 0) prefs.edit { putLong(PROGRAM + item.key, id) }
        }
    }

    private suspend fun remove(key: String) = lock.withLock { withContext(Dispatchers.IO) { removeLocked(key) } }

    /** Takes [key]'s card away, and its picture unless it is [keep]. */
    private fun removeLocked(key: String, keep: String? = null) {
        val id = prefs.getLong(PROGRAM + key, -1)
        if (id >= 0) {
            context.contentResolver.delete(TvContractCompat.buildWatchNextProgramUri(id), null, null)
            prefs.edit { remove(PROGRAM + key) }
        }
        posters(key).filter { it.name != keep }.forEach(File::delete)
    }

    /** Every card and its picture. */
    private suspend fun clear() = lock.withLock {
        withContext(Dispatchers.IO) {
            prefs.all.keys.filter { it.startsWith(PROGRAM) }.forEach { removeLocked(it.removePrefix(PROGRAM)) }
            folder.listFiles()?.filter { it.name.startsWith(TvWatchNextPlan.POSTER_PREFIX) }?.forEach(File::delete)
        }
    }

    private fun posters(key: String): List<File> {
        val names = prefs.getStringSet(POSTERS + key, emptySet()).orEmpty()
        prefs.edit { remove(POSTERS + key) }
        return names.map { File(folder, it) }
    }

    /** The picture of the card: the photo or video shown last, 1280 px, as a content URI the launcher may read. */
    private suspend fun poster(account: Account, item: TvContinue): Uri? {
        val name = TvWatchNextPlan.posterName(item.fileId, item.etag)
        val file = File(folder, name)
        if (!file.isFile) {
            val request = ImageRequest.Builder(context)
                .data(
                    NextcloudPreviewRequest(
                        accountKey = account.id.value,
                        serverUrl = account.serverUrl,
                        fileId = item.fileId,
                        etag = item.etag,
                        size = PreviewSize.LARGE,
                        mimeFallback = false,
                    ),
                )
                .size(POSTER_PIXELS)
                .allowHardware(false)
                .build()
            val bitmap = (imageLoader.get().execute(request) as? SuccessResult)?.image?.toBitmap() ?: return null
            folder.mkdirs()
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
        }
        prefs.edit { putStringSet(POSTERS + item.key, setOf(name)) }
        return TvChannelArtProvider.uri(context, name)
    }

    private companion object {
        const val TAG = "TvWatchNext"
        const val PREFS = "tv-watch-next"
        const val ACCOUNT = "account"
        const val PROGRAM = "program:"
        const val POSTERS = "posters:"
        const val FOLDER = "channel"
        const val POSTER_PIXELS = 1280
        const val JPEG_QUALITY = 85
    }
}
